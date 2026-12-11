package pro.minehouse.menu.wardrobe;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.entity.state.ItemDisplayEntityRenderState;
import net.minecraft.client.renderer.item.ItemModelResolver;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Avatar;
import net.minecraft.world.entity.Display;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.joml.Vector3f;

/** The flight display supplies identity and frames; the rendered torso supplies the seat. */
public final class FlightPetLayer extends RenderLayer<AvatarRenderState, PlayerModel> {
	static final RenderStateDataKey<Mount> MOUNT = RenderStateDataKey.create(() -> "minehouse:flight_pet");
	static final RenderStateDataKey<Integer> NATIVE_DISPLAY = RenderStateDataKey.create(() -> "minehouse:flight_pet_native");
	/** {@code size}: the pet's height as the server sized it, per unit of the wearer's scale. */
	record Mount(int displayId, ItemStackRenderState model, Identifier id, float widthX, float widthZ, float size) {
		Mount(int displayId, ItemStackRenderState model, Identifier id) { this(displayId, model, id, 1, 1); }
		Mount(int displayId, ItemStackRenderState model, Identifier id, float widthX, float widthZ) {
			this(displayId, model, id, widthX, widthZ, DEFAULT_SIZE);
		}
	}

	// Torso-local pixels, measured on the 26.3 gliding PlayerModel and the settled FIXED poses.
	// The jacket back is at +2.25 px. Seat the soles near mid-back, clear of the open wings.
	private static final float AVATAR_SCALE = 15 / 16f;
	private static final float SEAT_Y = 8f / 16;
	private static final float SEAT_Z = 2.31f / 16;
	/** Used when the display's scale hasn't arrived yet. */
	static final float DEFAULT_SIZE = .56f;

	FlightPetLayer(RenderLayerParent<AvatarRenderState, PlayerModel> parent) {
		super(parent);
	}

	static void extract(Avatar avatar, AvatarRenderState state, boolean preview, ItemModelResolver resolver) {
		state.setData(MOUNT, null);
		if (preview || !state.isFallFlying || state.isInvisible || state.isSpectator || avatar.isRemoved()) return;
		for (var passenger : avatar.getPassengers()) {
			if (!(passenger instanceof Display.ItemDisplay display) || display.isRemoved() || display.getVehicle() != avatar
					|| display.getItemTransform() != ItemDisplayContext.FIXED) continue;
			// Use the latest tracked stack, not the previous tick's display cache or a local animation clock.
			ItemStack stack = WardrobeSelf.passengerStack(display);
			Identifier id = alias(stack);
			if (id == null) continue;
			var item = new ItemStackRenderState();
			resolver.updateForNonLiving(item, stack, ItemDisplayContext.FIXED, display);
			if (!item.isEmpty()) {
				var transform = display.renderState();
				var scale = transform == null ? null : transform.transformation().get(display.calculateInterpolationProgress(
						Math.clamp(state.ageInTicks - avatar.tickCount, 0f, 1f))).scale();
				// Y is the neutral size; the flight display's X/Z ratios carry breathing only.
				float x = scale == null ? 1 : breathRatio(scale.x(), scale.y());
				float z = scale == null ? 1 : breathRatio(scale.z(), scale.y());
				float size = scale == null ? DEFAULT_SIZE : size(scale.y(), avatar.getScale());
				state.setData(MOUNT, new Mount(display.getId(), item, id, x, z, size));
				return;
			}
		}
	}

	/** The server sizes the pet as (standard size x wearer scale); take the wearer's scale back out. */
	static float size(float displayHeight, float wearerScale) {
		float size = displayHeight / (wearerScale > 0 ? wearerScale : 1);
		return Float.isFinite(size) && size >= .1f && size <= 3f ? size : DEFAULT_SIZE;
	}

	private static float breathRatio(float width, float height) {
		float ratio = width / height;
		return Float.isFinite(ratio) && ratio >= .98f && ratio <= 1.04f ? ratio : 1;
	}

	private static boolean isFixed(Display.ItemDisplay.ItemRenderState cached) {
		return cached != null && cached.itemTransform() == ItemDisplayContext.FIXED;
	}

	private static Identifier alias(ItemStack stack) {
		var id = stack.get(DataComponents.ITEM_MODEL);
		return !stack.isEmpty() && id != null && "minehouse-pet-flight".equals(id.getNamespace()) ? id : null;
	}

	/** Match only tracked flight item displays, not ordinary FIXED cosmetics. */
	public static boolean needsInitialNativeState(Display.ItemDisplay display) {
		return display.renderState() == null && display.getVehicle() instanceof Avatar && !display.isRemoved()
				&& display.getItemTransform() == ItemDisplayContext.FIXED && alias(display.getItemStack()) != null;
	}

	public static boolean markNativeDisplay(Display.ItemDisplay display, ItemDisplayEntityRenderState state) {
		var cached = display.itemRenderState();
		boolean isFlightDisplay = needsInitialNativeState(display)
				|| (display.getVehicle() instanceof Avatar && isFixed(cached) && alias(cached.itemStack()) != null);
		state.setData(NATIVE_DISPLAY, isFlightDisplay ? display.getId() : null);
		return isFlightDisplay;
	}

	@Override
	public void submit(PoseStack pose, SubmitNodeCollector collector, int light, AvatarRenderState state, float yRot, float xRot) {
		var mount = state.getData(MOUNT);
		if (mount == null) return;
		PlayerModel player = getParentModel();
		pose.pushPose();
		player.root().translateAndRotate(pose);
		player.body.translateAndRotate(pose);
		var torso = pose.last().pose();
		var seat = torso.transformPosition(0, SEAT_Y, SEAT_Z, new Vector3f());
		var scale = torso.getScale(new Vector3f()).mul(mount.size() / AVATAR_SCALE);
		pose.popPose();
		scale.x *= mount.widthX();
		scale.z *= mount.widthZ();
		// GroundPets.soleLift convention: most FIXED meshes are half a block below item centre.
		float soleLift = switch (mount.id().getPath()) {
			case "klyopka", "ashfox", "pirate_skot", "purchik", "solodok" -> 0; // Solodok's soles are at the FIXED pivot (Y=8).
			default -> .5f;
		};
		// The pose entering a world avatar submission is camera-relative translation, not a view
		// rotation. Keep the seat fixed to the posed back; the pet faces the flight heading
		// (body yaw) and leans with the body pitch so it sits on the back, not spins on it.
		pose.pushPose();
		pose.setIdentity();
		pose.translate(seat.x, seat.y, seat.z);
		pose.rotateDegrees(Axis.YP, -state.bodyRot);
		pose.rotateDegrees(Axis.XP, state.xRot);
		pose.scale(scale.x, scale.y, scale.z);
		if (soleLift != 0) pose.translate(0, soleLift, 0);
		pose.rotateDegrees(Axis.YP, 180); // ItemDisplayRenderer's FIXED half-turn
		mount.model().submit(pose, collector, light, OverlayTexture.NO_OVERLAY, state.outlineColor);
		pose.popPose();
		FlightPetSubmissions.layerSubmitted(collector, mount.displayId());
	}
}
