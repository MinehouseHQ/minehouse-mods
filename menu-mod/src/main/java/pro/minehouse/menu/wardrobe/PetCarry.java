package pro.minehouse.menu.wardrobe;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.entity.state.ItemDisplayEntityRenderState;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/**
 * A player carrying their pet (pet wheel «Взять на руки», cosmetics-mod {@code PetHold}), held like a
 * cargo in Deep Rock Galactic: both arms straight out, the pet in front of the chest, facing its owner.
 *
 * <p>The server moves the pet after the owner once a tick, a ping behind; with {@code pet_carry_at}
 * we draw the pet's display ourselves every frame from where the player is drawn, so it sits in the
 * hands without lag. Your own pet in first person goes low in front of the camera, with both your
 * arms under it ({@link #firstPerson}). Players without this mod see the server's position and the
 * arms hanging.
 */
public final class PetCarry {
	public record CarryPayload(int player, boolean carrying) implements CustomPacketPayload {
		static final Type<CarryPayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath(WardrobeNet.NS, "pet_carry"));
		static final StreamCodec<FriendlyByteBuf, CarryPayload> CODEC = CustomPacketPayload.codec(CarryPayload::write, CarryPayload::new);

		CarryPayload(FriendlyByteBuf buf) {
			this(buf.readVarInt(), buf.readBoolean());
		}

		void write(FriendlyByteBuf buf) {
			buf.writeVarInt(player);
			buf.writeBoolean(carrying);
		}

		@Override
		public Type<CarryPayload> type() {
			return TYPE;
		}
	}

	/**
	 * Which display is the carried pet and where the server holds it: {@code forward} from the
	 * owner's middle, its middle {@code chest} (or {@code crouching}) above the feet, {@code height} tall.
	 */
	public record CarryAtPayload(int player, int display, float forward, float chest, float crouching, float height) implements CustomPacketPayload {
		static final Type<CarryAtPayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath(WardrobeNet.NS, "pet_carry_at"));
		static final StreamCodec<FriendlyByteBuf, CarryAtPayload> CODEC = CustomPacketPayload.codec(CarryAtPayload::write, CarryAtPayload::new);

		CarryAtPayload(FriendlyByteBuf buf) {
			this(buf.readVarInt(), buf.readVarInt(), buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readFloat());
		}

		void write(FriendlyByteBuf buf) {
			buf.writeVarInt(player);
			buf.writeVarInt(display);
			buf.writeFloat(forward);
			buf.writeFloat(chest);
			buf.writeFloat(crouching);
			buf.writeFloat(height);
		}

		@Override
		public Type<CarryAtPayload> type() {
			return TYPE;
		}
	}

	/**
	 * How you see your own carried pet (cosmetics-mod {@code PetHold.view}): its middle {@code ahead}
	 * in front of the eye, its top {@code top} of that distance below the eye line. Tall and wide pets
	 * are moved out so they show whole instead of covering the view.
	 */
	/** The carried pet turned round, its face to the others (wheel «Показать мордой»). */
	public record CarryFacePayload(int player, boolean outward) implements CustomPacketPayload {
		static final Type<CarryFacePayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath(WardrobeNet.NS, "pet_carry_face"));
		static final StreamCodec<FriendlyByteBuf, CarryFacePayload> CODEC = CustomPacketPayload.codec(CarryFacePayload::write, CarryFacePayload::new);

		CarryFacePayload(FriendlyByteBuf buf) {
			this(buf.readVarInt(), buf.readBoolean());
		}

		void write(FriendlyByteBuf buf) {
			buf.writeVarInt(player);
			buf.writeBoolean(outward);
		}

		@Override
		public Type<CarryFacePayload> type() {
			return TYPE;
		}
	}

	public record CarryViewPayload(int player, float ahead, float top) implements CustomPacketPayload {
		static final Type<CarryViewPayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath(WardrobeNet.NS, "pet_carry_view"));
		static final StreamCodec<FriendlyByteBuf, CarryViewPayload> CODEC = CustomPacketPayload.codec(CarryViewPayload::write, CarryViewPayload::new);

		CarryViewPayload(FriendlyByteBuf buf) {
			this(buf.readVarInt(), buf.readFloat(), buf.readFloat());
		}

		void write(FriendlyByteBuf buf) {
			buf.writeVarInt(player);
			buf.writeFloat(ahead);
			buf.writeFloat(top);
		}

		@Override
		public Type<CarryViewPayload> type() {
			return TYPE;
		}
	}

	/**
	 * Your own pet in first person, as big as in the world, close in front of you and facing you:
	 * its middle {@code VIEW_AHEAD + VIEW_AHEAD_PER_HEIGHT * height} ahead of the eye and its top
	 * {@code VIEW_TOP} of that below the eye line, so the hands at its sides sink into it.
	 */
	private static final float VIEW_AHEAD = .6F, VIEW_AHEAD_PER_HEIGHT = .4F, VIEW_TOP = .05F;
	/** The first-person arms (two-handed map hands): down, ahead and tilted under the pet. */
	public static final float ARMS_Y = .1F, ARMS_Z = -.72F, ARMS_TILT = 0, ARMS_IN = .06F;
	/** The display's pitch per degree of the camera's, so the pet (facing you) tilts with your view. */
	private static final float PET_TILT = -1;
	/**
	 * Sway in first person. Each frame we measure how fast the camera turns and moves (from the
	 * interpolated view, so it is smooth between ticks, then low-passed), and the pet and arms aim to
	 * lag behind it: turning, {@code SWAY_TURN} seconds of the turn; moving, {@code SWAY_MOVE} seconds
	 * of the change in speed (fast minus slow average, so a steady walk or fall leaves no offset). The
	 * aim is soft-limited ({@code tanh}) to {@code SWAY_MAX_DEG} / {@code SWAY_MAX_POS} (up and down
	 * {@code SWAY_MAX_UP}), never clamped hard, and a spring ({@code SWAY_K}, damping {@code SWAY_DAMP},
	 * a little under critical) follows it, so a jump or a flick bobs once instead of jittering.
	 */
	private static final float SWAY_TURN = .05F, SWAY_MAX_DEG = 10, SWAY_MOVE = .06F, SWAY_MAX_POS = .08F,
			SWAY_MAX_UP = .05F, SWAY_K = 110, SWAY_DAMP = 15, SWAY_FAST = .04F, SWAY_SLOW = .3F;

	/** Sway now: yaw and pitch, degrees, and camera-space offset (right, up, forward), blocks. */
	private static float swayYaw, swayPitch, swayX, swayY, swayZ;
	private static float swayYawV, swayPitchV, swayXV, swayYV, swayZV;
	/** Low-passed camera turn (degrees/s) and fast and slow movement (blocks/s, camera space). */
	private static float turnYaw, turnPitch;
	private static final float[] moveFast = new float[3], moveSlow = new float[3];
	private static float lastYaw, lastPitch;
	private static Vec3 lastEye;
	private static long lastNanos;

	private static final Set<Integer> carrying = new HashSet<>();
	/** By player id; {@link #byDisplay} finds the same from the pet's display. */
	private static final Map<Integer, CarryAtPayload> at = new HashMap<>();
	private static final Map<Integer, CarryAtPayload> byDisplay = new HashMap<>();
	/** Per player: how the carried pet is seen from their eyes; absent from an older server, the defaults apply. */
	private static final Map<Integer, CarryViewPayload> views = new HashMap<>();
	/** Players whose carried pet faces away from them. */
	private static final Set<Integer> outward = new HashSet<>();

	private PetCarry() {
	}

	static void init() {
		PayloadTypeRegistry.clientboundPlay().register(CarryPayload.TYPE, CarryPayload.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(CarryAtPayload.TYPE, CarryAtPayload.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(CarryViewPayload.TYPE, CarryViewPayload.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(CarryFacePayload.TYPE, CarryFacePayload.CODEC);
		ClientPlayNetworking.registerGlobalReceiver(CarryPayload.TYPE, (payload, context) -> {
			if (payload.carrying()) {
				carrying.add(payload.player());
			} else {
				carrying.remove(payload.player());
				views.remove(payload.player());
				outward.remove(payload.player());
				var old = at.remove(payload.player());
				if (old != null) {
					byDisplay.remove(old.display());
				}
			}
		});
		ClientPlayNetworking.registerGlobalReceiver(CarryAtPayload.TYPE, (payload, context) -> {
			carrying.add(payload.player());
			var old = at.put(payload.player(), payload);
			if (old != null) {
				byDisplay.remove(old.display());
			}
			byDisplay.put(payload.display(), payload);
		});
		ClientPlayNetworking.registerGlobalReceiver(CarryViewPayload.TYPE, (payload, context) -> views.put(payload.player(), payload));
		ClientPlayNetworking.registerGlobalReceiver(CarryFacePayload.TYPE, (payload, context) -> {
			if (payload.outward()) outward.add(payload.player());
			else outward.remove(payload.player());
		});
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
			carrying.clear();
			views.clear();
			outward.clear();
			at.clear();
			byDisplay.clear();
		});
	}

	/**
	 * Carrying, the body turns with the head at once (vanilla lets the body trail up to 50° behind,
	 * and the pet held in front of the body would end up off to a side of where the player looks).
	 */
	public static void extract(AvatarRenderState state) {
		if (!carrying.contains(state.id)) {
			return;
		}
		state.bodyRot += state.yRot;
		state.yRot = 0;
	}

	/** After vanilla posed the model: both arms out in front, a little in, under the pet. */
	public static void pose(AvatarRenderState state, HumanoidModel<?> model) {
		if (!carrying.contains(state.id)) {
			return;
		}
		float breathe = Mth.sin(state.ageInTicks * .09F) * .03F;
		model.rightArm.xRot = -1.2F + breathe;
		model.rightArm.yRot = -.34F;
		model.rightArm.zRot = 0.0F;
		model.leftArm.xRot = -1.2F + breathe;
		model.leftArm.yRot = .34F;
		model.leftArm.zRot = 0.0F;
	}

	/** The carried pet's display is drawn where we put it, even when the server's lagging spot is off screen. */
	public static boolean isCarried(Entity entity) {
		return byDisplay.containsKey(entity.getId()) && owner(byDisplay.get(entity.getId())) != null;
	}

	/** Draws a carried pet's display in its owner's hands this frame instead of at the server's spot. */
	public static void place(Display.ItemDisplay display, ItemDisplayEntityRenderState state, float partialTick) {
		CarryAtPayload c = byDisplay.get(display.getId());
		Player owner = c == null ? null : owner(c);
		if (owner == null) {
			return;
		}
		Vec3 pos;
		float yaw;
		float pitch = 0;
		float half = c.height() / 2;
		if (firstPerson(owner)) {
			Vec3 eye = owner.getEyePosition(partialTick);
			sway(owner, partialTick);
			yaw = owner.getViewYRot(partialTick) + swayYaw;
			pitch = owner.getViewXRot(partialTick) + swayPitch;
			CarryViewPayload v = views.get(c.player());
			float ahead = (v != null ? v.ahead() : VIEW_AHEAD + VIEW_AHEAD_PER_HEIGHT * c.height()) + swayZ;
			float down = (v != null ? v.top() : VIEW_TOP) * ahead + half - swayY;
			// Held like the arms, fixed to the camera: its middle at (ahead, down) in camera space and
			// its up along the camera's up, so it tilts with the hands when you look down or up.
			double p = Math.toRadians(pitch);
			double horiz = ahead * Math.cos(p) - (down + half) * Math.sin(p);
			double vert = -ahead * Math.sin(p) - (down + half) * Math.cos(p);
			double y = Math.toRadians(yaw);
			// Right of the camera is (-cos yaw, 0, -sin yaw).
			pos = new Vec3(eye.x - Math.sin(y) * horiz - Math.cos(y) * swayX, eye.y + vert, eye.z + Math.cos(y) * horiz - Math.sin(y) * swayX);
		} else {
			Vec3 feet = owner.getPosition(partialTick);
			// The head's yaw: the body is drawn turned with it ({@link #extract}).
			yaw = Mth.rotLerp(partialTick, owner.yHeadRotO, owner.yHeadRot);
			double y = Math.toRadians(yaw);
			double up = (owner.isCrouching() ? c.crouching() : c.chest()) - half;
			pos = new Vec3(feet.x - Math.sin(y) * c.forward(), feet.y + up, feet.z + Math.cos(y) * c.forward());
		}
		state.x = pos.x;
		state.y = pos.y;
		state.z = pos.z;
		// Held facing its owner, tilted with the camera in first person.
		boolean out = outward.contains(c.player());
		state.entityYRot = out ? yaw : yaw + 180;
		state.entityXRot = (out ? -PET_TILT : PET_TILT) * pitch;
	}

	/**
	 * Steps the first-person sway to this frame (see {@link #SWAY_TURN}). Called for every draw of the
	 * pet, so a second call in the same frame only reuses what the first one worked out.
	 */
	private static void sway(Player owner, float partialTick) {
		long now = System.nanoTime();
		float dt = (now - lastNanos) / 1e9F;
		if (lastNanos != 0 && dt < .001F) {
			return;
		}
		float yaw = owner.getViewYRot(partialTick), pitch = owner.getViewXRot(partialTick);
		Vec3 eye = owner.getEyePosition(partialTick);
		if (lastNanos == 0 || dt > .25F || lastEye == null || eye.distanceToSqr(lastEye) > 4) {
			swayYaw = swayPitch = swayX = swayY = swayZ = 0;
			swayYawV = swayPitchV = swayXV = swayYV = swayZV = 0;
			turnYaw = turnPitch = 0;
			java.util.Arrays.fill(moveFast, 0);
			java.util.Arrays.fill(moveSlow, 0);
		} else {
			double y = Math.toRadians(yaw);
			Vec3 d = eye.subtract(lastEye).scale(1 / dt);
			float[] move = {
					(float) (-d.x * Math.cos(y) - d.z * Math.sin(y)),
					(float) d.y,
					(float) (-d.x * Math.sin(y) + d.z * Math.cos(y))};
			float fast = 1 - (float) Math.exp(-dt / SWAY_FAST), slow = 1 - (float) Math.exp(-dt / SWAY_SLOW);
			turnYaw += (Mth.wrapDegrees(yaw - lastYaw) / dt - turnYaw) * fast;
			turnPitch += ((pitch - lastPitch) / dt - turnPitch) * fast;
			for (int i = 0; i < 3; i++) {
				moveFast[i] += (move[i] - moveFast[i]) * fast;
				moveSlow[i] += (move[i] - moveSlow[i]) * slow;
			}
			float aimYaw = -soft(turnYaw * SWAY_TURN, SWAY_MAX_DEG);
			float aimPitch = -soft(turnPitch * SWAY_TURN, SWAY_MAX_DEG);
			float aimX = -soft((moveFast[0] - moveSlow[0]) * SWAY_MOVE, SWAY_MAX_POS);
			float aimY = -soft((moveFast[1] - moveSlow[1]) * SWAY_MOVE, SWAY_MAX_UP);
			float aimZ = -soft((moveFast[2] - moveSlow[2]) * SWAY_MOVE, SWAY_MAX_POS);
			// Small steps keep the spring stable at low frame rates.
			for (float left = dt; left > 0; left -= .005F) {
				float h = Math.min(left, .005F);
				swayYawV += (SWAY_K * (aimYaw - swayYaw) - SWAY_DAMP * swayYawV) * h;
				swayPitchV += (SWAY_K * (aimPitch - swayPitch) - SWAY_DAMP * swayPitchV) * h;
				swayXV += (SWAY_K * (aimX - swayX) - SWAY_DAMP * swayXV) * h;
				swayYV += (SWAY_K * (aimY - swayY) - SWAY_DAMP * swayYV) * h;
				swayZV += (SWAY_K * (aimZ - swayZ) - SWAY_DAMP * swayZV) * h;
				swayYaw += swayYawV * h;
				swayPitch += swayPitchV * h;
				swayX += swayXV * h;
				swayY += swayYV * h;
				swayZ += swayZV * h;
			}
		}
		lastNanos = now;
		lastYaw = yaw;
		lastPitch = pitch;
		lastEye = eye;
	}

	/** {@code x}, smoothly limited to ±{@code max}. */
	private static float soft(float x, float max) {
		return max * (float) Math.tanh(x / max);
	}

	/** First-person sway for the arms, so they move with the pet: yaw, pitch (degrees) and right, up, forward (blocks). */
	public static float swayYaw() {
		return swayYaw;
	}

	public static float swayPitch() {
		return swayPitch;
	}

	public static float swayX() {
		return swayX;
	}

	public static float swayY() {
		return swayY;
	}

	public static float swayZ() {
		return swayZ;
	}

	/** Your own carried pet seen from your eyes: drawn low ahead of the camera, held by both first-person arms. */
	public static boolean firstPerson() {
		Minecraft mc = Minecraft.getInstance();
		return mc.player != null && at.containsKey(mc.player.getId()) && firstPerson(mc.player);
	}

	private static boolean firstPerson(Player owner) {
		Minecraft mc = Minecraft.getInstance();
		return owner == mc.player && mc.options.getCameraType().isFirstPerson() && mc.getCameraEntity() == owner && !PetPat.cameraOut();
	}

	private static Player owner(CarryAtPayload c) {
		Minecraft mc = Minecraft.getInstance();
		return mc.level != null && mc.level.getEntity(c.player()) instanceof Player p && !p.isRemoved() ? p : null;
	}
}
