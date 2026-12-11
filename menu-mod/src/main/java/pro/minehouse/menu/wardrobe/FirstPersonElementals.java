package pro.minehouse.menu.wardrobe;

import java.util.WeakHashMap;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.item.CuboidItemModelWrapper;
import net.minecraft.client.renderer.item.ItemModel;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.state.level.PlayerRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.client.resources.model.geometry.ItemQuads;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.PlayerModelType;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.joml.Quaternionf;
import pro.minehouse.menu.mixin.ItemStackRenderStateAccess;
import pro.minehouse.menu.mixin.LayerRenderStateAccess;

/** Independent viewmodel overlay; it never resolves from an item in the player's inventory. */
public final class FirstPersonElementals {
	// Model identities change on a resource reload. Old bakes can be collected without a reload hook.
	private static final WeakHashMap<ItemModel, ItemStackRenderState> reflectedFrames = new WeakHashMap<>();
	private static final WeakHashMap<ItemModel, ItemStackRenderState> plainFrames = new WeakHashMap<>();

	private FirstPersonElementals() {}

	/** Whether any elemental belt is worn right now (public for the hand mixin). */
	public static boolean worn() {
		return equipped(WardrobeNet.state) != null;
	}

	static String equipped(WardrobeNet.State state) {
		if (state == null) return null;
		return switch (state.worn().get("belt")) {
			case "elemental_ember" -> "ember";
			case "elemental_rime" -> "rime";
			case "elemental_end" -> "end";
			case "elemental_water" -> "water";
			case "elemental_magma" -> "magma";
			case "elemental_wind" -> "wind";
			case null, default -> null;
		};
	}

	static Identifier modelId(String kind, HumanoidArm arm, PlayerModelType width, long gameTick) {
		return modelId(kind, arm, width, gameTick, 0);
	}

	static Identifier modelId(String kind, HumanoidArm arm, PlayerModelType width, long gameTick, float partial) {
		String part = arm == HumanoidArm.RIGHT ? "right_arm" : "left_arm";
		String suffix = width == PlayerModelType.WIDE ? "_wide" : "";
		String variant = "ember".equals(kind) ? "ember/first_person" : kind; // Magma/Wind use their world models
		return Identifier.fromNamespaceAndPath("minehouse-menu", "elemental/" + variant + "/" + part + suffix + "/f" + ElementalLimbLayer.renderFrame(kind, gameTick, partial));
	}

	/**
	 * Overlay on every arm the vanilla hand pass actually draws: the empty main hand (also while the
	 * other hand holds something, or during the swap animation) and the map hands.
	 */
	public static void skinArm(Minecraft mc, PlayerRenderState player, HumanoidArm arm,
			PoseStack pose, SubmitNodeCollector nodes, int light) {
		if (mc.player == null) return;
		AvatarRenderState avatar = player.avatarRenderState;
		if (avatar == null || avatar.id != mc.player.getId() || avatar.isInvisible || avatar.isSpectator || avatar.skin == null) return;
		PlayerModel model = mc.getEntityRenderDispatcher().getRenderer(avatar).getModel();
		ModelPart part = arm == HumanoidArm.RIGHT ? model.rightArm : model.leftArm;
		draw(mc, mc.player, arm, avatar.skin.model(), part, pose, nodes, light, OverlayTexture.NO_OVERLAY);
	}

	/** Draw a limb-local cosmetic on an already posed, visible vanilla or Punchy arm. */
	static void draw(Minecraft mc, LocalPlayer wearer, HumanoidArm arm, PlayerModelType width, ModelPart part,
			PoseStack pose, SubmitNodeCollector nodes, int light, int overlay) {
		if (mc.player != wearer || mc.getCameraEntity() != wearer || !mc.options.getCameraType().isFirstPerson()
				|| wearer.isSpectator() || wearer.isInvisible() || !part.visible || part.skipDraw) return;
		String kind = equipped(WardrobeNet.state);
		if (kind == null) return;
		boolean nativeArt = ElementalLimbLayer.nativeMount(kind);
		ItemStackRenderState frame = frame(mc, modelId(kind, arm, width, wearer.level().getGameTime(),
				mc.getDeltaTracker().getGameTimeDeltaPartialTick(false)), nativeArt);
		if (frame == null) return;
		pose.pushPose();
		try {
			// ModelPart is the renderer's source of truth; Punchy applies extra animated
			// matrices here that are not present in the plain PartPose fields.
			part.translateAndRotate(pose);
			// Magma/Wind art faces +Z: a second flip keeps the winding (see ElementalLimbLayer.limbFrame).
			pose.scale(1, -1, nativeArt ? -1 : 1);
			String sleeve = arm == HumanoidArm.RIGHT ? "right_sleeve" : "left_sleeve";
			if (part.hasChild(sleeve)) {
				float scale = ElementalSkinFit.activeScale(part.getChild(sleeve), true);
				ElementalSkinFit.arm(pose, arm, width == PlayerModelType.SLIM, scale, nativeArt);
			}
			frame.submit(pose, nodes, light, overlay, 0);
		} finally {
			pose.popPose();
		}
	}

	static void applyArmPose(PoseStack pose, PartPose part) {
		pose.translate(part.x() / 16, part.y() / 16, part.z() / 16);
		pose.last().rotate(new Quaternionf().rotationZYX(part.zRot(), part.yRot(), part.xRot()));
		pose.scale(part.xScale(), -part.yScale(), part.zScale());
	}

	private static ItemStackRenderState frame(Minecraft mc, Identifier id, boolean nativeArt) {
		// Only plain cuboid assets are supported. Missing models and deliberate empty frames draw nothing.
		if (!(mc.getModelManager().getItemModel(id) instanceof CuboidItemModelWrapper model)) return null;
		return (nativeArt ? plainFrames : reflectedFrames).computeIfAbsent(model, key -> {
			var out = new ItemStackRenderState();
			var access = (ItemStackRenderStateAccess) out;
			access.minehouse$displayContext(ItemDisplayContext.FIXED);
			key.update(out, ItemStack.EMPTY, mc.getItemModelResolver(), ItemDisplayContext.FIXED, mc.level, null, 0);
			for (int i = 0; i < access.minehouse$activeLayerCount(); i++) {
				var layer = access.minehouse$layers()[i];
				var quads = ((LayerRenderStateAccess) layer).minehouse$quads();
				layer.setQuads(ItemQuads.split(quads.all().stream().map(FirstPersonElementals::reverseWinding).toList()));
			}
			return out;
		});
	}

	static BakedQuad reverseWinding(BakedQuad quad) {
		// A local Y reflection flips front/back in the culled item pipeline. Preserve the original
		// normal (transformed by PoseStack) and move each UV with its vertex.
		return new BakedQuad(quad.position0(), quad.position3(), quad.position2(), quad.position1(),
				quad.packedUV0(), quad.packedUV3(), quad.packedUV2(), quad.packedUV1(), quad.direction(), quad.materialInfo());
	}
}
