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
 * cargo in Deep Rock Galactic: both arms straight out, the pet in front of the chest.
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
	 * Your own pet in first person, in camera space: {@code VIEW_AHEAD + VIEW_AHEAD_PER_HEIGHT * height}
	 * ahead of the eye (a bigger pet further off, so any pet fills the lower part of the screen
	 * and stays under the crosshair), its bottom {@code VIEW_BOTTOM} of that distance below the eye line (on the hands).
	 */
	private static final float VIEW_AHEAD = .45F, VIEW_AHEAD_PER_HEIGHT = 1.7F, VIEW_BOTTOM = .6F;
	/** The first-person arms (two-handed map hands): down, ahead and tilted under the pet. */
	public static final float ARMS_Y = .1F, ARMS_Z = -.72F, ARMS_TILT = 0, ARMS_IN = .12F;
	/** The camera's pitch moves the held pet only this much, so looking down doesn't push it into the ground. */
	private static final float VIEW_PITCH = .5F;

	private static final Set<Integer> carrying = new HashSet<>();
	/** By player id; {@link #byDisplay} finds the same from the pet's display. */
	private static final Map<Integer, CarryAtPayload> at = new HashMap<>();
	private static final Map<Integer, CarryAtPayload> byDisplay = new HashMap<>();

	private PetCarry() {
	}

	static void init() {
		PayloadTypeRegistry.clientboundPlay().register(CarryPayload.TYPE, CarryPayload.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(CarryAtPayload.TYPE, CarryAtPayload.CODEC);
		ClientPlayNetworking.registerGlobalReceiver(CarryPayload.TYPE, (payload, context) -> {
			if (payload.carrying()) {
				carrying.add(payload.player());
			} else {
				carrying.remove(payload.player());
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
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
			carrying.clear();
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
		if (c == null) {
			return;
		}
		Player owner = owner(c);
		if (owner == null) {
			return;
		}
		Vec3 pos;
		float yaw;
		if (firstPerson(owner)) {
			Vec3 eye = owner.getEyePosition(partialTick);
			yaw = owner.getViewYRot(partialTick);
			float pitch = Mth.clamp(owner.getViewXRot(partialTick), -60, 80) * VIEW_PITCH;
			float ahead = VIEW_AHEAD + VIEW_AHEAD_PER_HEIGHT * c.height();
			float down = VIEW_BOTTOM * ahead - c.height() / 2;
			// Camera space (ahead, down) turned by the softened pitch, then by the yaw.
			double p = Math.toRadians(pitch);
			double horiz = ahead * Math.cos(p) - down * Math.sin(p);
			double vert = -ahead * Math.sin(p) - down * Math.cos(p);
			double y = Math.toRadians(yaw);
			pos = new Vec3(eye.x - Math.sin(y) * horiz, eye.y + vert - c.height() / 2, eye.z + Math.cos(y) * horiz);
		} else {
			Vec3 feet = owner.getPosition(partialTick);
			// The head's yaw: the body is drawn turned with it ({@link #extract}).
			yaw = Mth.rotLerp(partialTick, owner.yHeadRotO, owner.yHeadRot);
			double y = Math.toRadians(yaw);
			double up = (owner.isCrouching() ? c.crouching() : c.chest()) - c.height() / 2;
			pos = new Vec3(feet.x - Math.sin(y) * c.forward(), feet.y + up, feet.z + Math.cos(y) * c.forward());
		}
		state.x = pos.x;
		state.y = pos.y;
		state.z = pos.z;
		state.entityYRot = yaw;
	}

	/** How far up the first-person arms turn, degrees, to stay under the pet that only half follows the pitch. */
	public static float armsPitch(float viewXRot) {
		float pitch = Mth.clamp(viewXRot, -60, 80);
		return pitch - pitch * VIEW_PITCH;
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
