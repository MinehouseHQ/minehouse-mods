package pro.minehouse.menu.wardrobe;

import java.util.ArrayList;
import java.util.List;
import java.util.WeakHashMap;
import java.util.function.Function;

import com.mojang.blaze3d.vertex.PoseStack;
import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.item.CuboidItemModelWrapper;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.client.resources.model.geometry.ItemQuads;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.PlayerModelType;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import pro.minehouse.menu.mixin.ItemStackRenderStateAccess;
import pro.minehouse.menu.mixin.LayerRenderStateAccess;

/** Client-rendered belts dress the avatar's posed limbs, not the waist. */
final class ElementalLimbLayer extends RenderLayer<AvatarRenderState, PlayerModel> {
	record LimbModel(Limb limb, ItemStackRenderState model, boolean nativeMount) {}
	static final RenderStateDataKey<List<LimbModel>> MODELS = RenderStateDataKey.create(() -> "minehouse:elemental_limbs");
	private static final String MANTIS = "mantis";
	private static final int FRAMES = 96;
	// tools/native_frames.py: Magma cross-fades for 48 ticks at 2 frames per tick; Wind's wisps repeat
	// every 20 ticks at 3 frames per tick (three equal copies, one full turn takes 60 ticks).
	private static int nativeTicks(String kind) { return "wind".equals(kind) ? 60 : 48; }
	private static int nativeSamples(String kind) { return "wind".equals(kind) ? 2 : 2; }
	static int nativeFrames(String kind) { return nativeTicks(kind) * nativeSamples(kind); }
	private static final int SMOOTH_SAMPLES_PER_TICK = 3;
	// Plain baked cuboid models are immutable and their identities are replaced on pack reload.
	private static final WeakHashMap<CuboidItemModelWrapper, ItemStackRenderState> reflected = new WeakHashMap<>();
	private static final WeakHashMap<CuboidItemModelWrapper, ItemStackRenderState> unreflected = new WeakHashMap<>();

	ElementalLimbLayer(RenderLayerParent<AvatarRenderState, PlayerModel> parent) {
		super(parent);
	}

	static String kind(String id) {
		return "afterlife_mantis".equals(id) ? MANTIS : animatedKind(id);
	}

	static String animatedKind(String id) {
		return switch (id) {
			case "elemental_ember" -> "ember";
			case "elemental_rime" -> "rime";
			case "elemental_end" -> "end";
			case "elemental_water" -> "water";
			case "elemental_magma" -> "magma";
			case "elemental_wind" -> "wind";
			case null, default -> null;
		};
	}

	static boolean nativeMount(String kind) {
		return "magma".equals(kind) || "wind".equals(kind);
	}

	/** Whole game tick within a legacy baked loop. */
	static int loopFrame(long gameTime) {
		return Math.floorMod(gameTime, FRAMES);
	}

	static int samplesPerTick(String kind) {
		return "end".equals(kind) || "water".equals(kind) ? 1 : SMOOTH_SAMPLES_PER_TICK;
	}

	static int frameAtTick(String kind, int tick, float partial) {
		int samples = samplesPerTick(kind);
		return tick * samples + Math.clamp((int) (partial * samples), 0, samples - 1);
	}

	static int renderFrame(String kind, long tick, float partial) {
		if (nativeMount(kind)) {
			int samples = nativeSamples(kind);
			return Math.floorMod(tick, nativeTicks(kind)) * samples + Math.clamp((int) (partial * samples), 0, samples - 1);
		}
		return frameAtTick(kind, loopFrame(tick), partial);
	}

	static int renderFrame(String kind, long tick) {
		Minecraft mc = Minecraft.getInstance();
		return renderFrame(kind, tick, mc == null ? 0f : mc.getDeltaTracker().getGameTimeDeltaPartialTick(false));
	}

	static List<LimbModel> resolve(String kind, boolean slim, int frame,
			Function<Identifier, ItemStackRenderState> bake) {
		boolean mantis = MANTIS.equals(kind);
		if (mantis) frame = 0;
		else if (frame < 0 || frame >= (nativeMount(kind) ? nativeFrames(kind) : FRAMES * samplesPerTick(kind))) return null;
		var limbs = mantis ? Limb.ARMS : "wind".equals(kind) ? Limb.WITH_BODY : Limb.LIMBS;
		var models = new ArrayList<LimbModel>(limbs.length);
		for (Limb limb : limbs) {
			var out = bake.apply(limb.itemId(kind, slim, frame));
			if (out == null || out.isEmpty()) return null;
			models.add(new LimbModel(limb, out, nativeMount(kind)));
		}
		return models;
	}

	static void extract(AvatarRenderState state, String kind, int frame, Function<Identifier, ItemStackRenderState> bake) {
		if (!visible(state) || state.skin == null) return;
		var models = resolve(kind, state.skin.model() == PlayerModelType.SLIM, frame, bake);
		if (models != null) {
			state.setData(MODELS, models);
			if (nativeMount(kind)) state.setData(ElementalSkinTexture.KIND, kind);
		}
	}

	static ItemStackRenderState bake(Minecraft mc, Identifier id) {
		String path = id.getPath();
		return bakeFixed(mc, id, !(path.startsWith("elemental/magma/") || path.startsWith("elemental/wind/")));
	}

	static ItemStackRenderState bakeFixed(Minecraft mc, Identifier id, boolean reverse) {
		// Missing models and non-cuboid item overrides are not valid elemental geometry.
		if (!(mc.getModelManager().getItemModel(id) instanceof CuboidItemModelWrapper model)) return null;
		return (reverse ? reflected : unreflected).computeIfAbsent(model, ignored -> {
			var out = new ItemStackRenderState();
			var stack = new ItemStack(Items.PAPER);
			stack.set(DataComponents.ITEM_MODEL, id);
			mc.getItemModelResolver().updateForTopItem(out, stack, ItemDisplayContext.FIXED, mc.level, null, 0);
			if (!reverse) return out;
			var layers = (ItemStackRenderStateAccess) out;
			for (int i = 0; i < layers.minehouse$activeLayerCount(); i++) {
				var layer = layers.minehouse$layers()[i];
				var quads = ((LayerRenderStateAccess) layer).minehouse$quads();
				layer.setQuads(ItemQuads.split(quads.all().stream().map(ElementalLimbLayer::reverseWinding).toList()));
			}
			return out;
		});
	}

	/** The Y reflection changes handedness. Keep outward faces front-facing in vanilla's culled item passes. */
	static BakedQuad reverseWinding(BakedQuad q) {
		return new BakedQuad(q.position0(), q.position3(), q.position2(), q.position1(),
				q.packedUV0(), q.packedUV3(), q.packedUV2(), q.packedUV1(), q.direction(), q.materialInfo());
	}

	private static boolean visible(AvatarRenderState state) {
		return !state.isInvisible && !state.isSpectator;
	}

	@Override
	public void submit(PoseStack poses, SubmitNodeCollector collector, int light, AvatarRenderState state, float yRot, float xRot) {
		var models = state.getData(MODELS);
		if (models == null || !visible(state) || state.skin == null) return;
		PlayerModel model = getParentModel();
		boolean slim = state.skin.model() == PlayerModelType.SLIM;
		for (LimbModel attached : models) {
			Limb limb = attached.limb();
			ModelPart part = limb.part(model);
			if (!model.root().visible || !part.visible || part.skipDraw) continue;
			poses.pushPose();
			limbFrame(model, part, poses, attached.nativeMount());
			limb.fitSkin(model, poses, slim, attached.nativeMount());
			attached.model().submit(poses, collector, light, OverlayTexture.NO_OVERLAY, state.outlineColor);
			poses.popPose();
		}
	}

	/** Identity FIXED items: (8,8,8) is the pivot, native X/Z, item +Y points opposite model +Y. */
	static void limbFrame(PlayerModel model, ModelPart part, PoseStack poses) {
		limbFrame(model, part, poses, false);
	}

	static void limbFrame(PlayerModel model, ModelPart part, PoseStack poses, boolean nativeMount) {
		model.root().translateAndRotate(poses);
		part.translateAndRotate(poses);
		// Magma/Wind use the demo's +Z-forward art. Two flips preserve winding.
		poses.scale(1, -1, nativeMount ? -1 : 1);
	}

	enum Limb {
		RIGHT_ARM("right_arm", true), LEFT_ARM("left_arm", true), RIGHT_LEG("right_leg", false), LEFT_LEG("left_leg", false),
		BODY("body", true);

		private static final Limb[] WITH_BODY = values();
		private static final Limb[] LIMBS = { RIGHT_ARM, LEFT_ARM, RIGHT_LEG, LEFT_LEG };
		private static final Limb[] ARMS = { RIGHT_ARM, LEFT_ARM };
		private final String path;
		private final boolean widthVariant;

		Limb(String path, boolean widthVariant) {
			this.path = path;
			this.widthVariant = widthVariant;
		}

		Identifier itemId(String kind, boolean slim, int frame) {
			return Identifier.fromNamespaceAndPath("minehouse-menu", "elemental/" + kind + "/" + path
					+ (widthVariant && !slim ? "_wide" : "") + "/f" + frame);
		}

		ModelPart part(PlayerModel model) {
			return switch (this) {
				case RIGHT_ARM -> model.rightArm;
				case LEFT_ARM -> model.leftArm;
				case RIGHT_LEG -> model.rightLeg;
				case LEFT_LEG -> model.leftLeg;
				case BODY -> model.body;
			};
		}

		void fitSkin(PlayerModel model, PoseStack poses, boolean slim, boolean nativeArt) {
			ModelPart shell = switch (this) {
				case RIGHT_ARM -> model.rightSleeve;
				case LEFT_ARM -> model.leftSleeve;
				case RIGHT_LEG -> model.rightPants;
				case LEFT_LEG -> model.leftPants;
				case BODY -> null;
			};
			if (shell == null) return;
			HumanoidArm side = this == RIGHT_ARM || this == RIGHT_LEG ? HumanoidArm.RIGHT : HumanoidArm.LEFT;
			float scale = ElementalSkinFit.activeScale(shell, false);
			if (this == RIGHT_ARM || this == LEFT_ARM) ElementalSkinFit.arm(poses, side, slim, scale, nativeArt);
			else ElementalSkinFit.leg(poses, side, scale, nativeArt);
		}
	}
}
