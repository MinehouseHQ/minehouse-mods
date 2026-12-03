package pro.minehouse.menu.wardrobe;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Passing out from drink (brewery-mod {@code Passout}): the server says that you lie, and the camera leaves your head and
 * stands beside you and above, looking down at you on the ground (third person, like stroking a pet but with the lying body in full view). You see yourself
 * lying and cannot get up before the server lets you. The server repeats "on" now and then and says "off" when you rise;
 * if it falls silent the shot ends by itself.
 */
public final class PassoutCamera {
	private static final float BLEND = 8;
	/** Ticks without word from the server after which the shot ends. */
	private static final long SILENCE = 80;

	public record Payload(boolean on) implements CustomPacketPayload {
		static final Type<Payload> TYPE = new Type<>(Identifier.fromNamespaceAndPath("minehouse-brewery", "passout"));
		static final StreamCodec<FriendlyByteBuf, Payload> CODEC = CustomPacketPayload.codec((p, buf) -> buf.writeBoolean(p.on()), buf -> new Payload(buf.readBoolean()));

		@Override
		public Type<Payload> type() {
			return TYPE;
		}
	}

	public record Shot(Vec3 position, float yRot, float xRot) {
	}

	private static boolean on;
	private static long since, heard;
	private static long ticks;
	private static long offAt = -1;

	private PassoutCamera() {
	}

	static void init() {
		PayloadTypeRegistry.clientboundPlay().register(Payload.TYPE, Payload.CODEC);
		ClientPlayNetworking.registerGlobalReceiver(Payload.TYPE, (payload, context) -> context.client().execute(() -> receive(payload.on())));
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> reset());
		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			ticks++;
			if (on) {
				noLeaveButton(client);
			}
			if (on && ticks - heard > SILENCE) {
				receive(false);
			}
		});
	}

	/**
	 * The sleeper's screen has a "leave bed" button: while you are passed out it is taken away (the server holds you down
	 * anyway). Found by its text (the translation key), and every button of the bed screen goes too, so it does not matter what
	 * the screen is called in this version of the game.
	 */
	private static void noLeaveButton(Minecraft mc) {
		var screen = mc.gui.screen();
		if (screen == null) {
			return;
		}
		boolean bed = screen.getClass().getSimpleName().contains("InBed");
		for (var child : screen.children()) {
			if (child instanceof net.minecraft.client.gui.components.Button button) {
				boolean leave = button.getMessage().getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents t
						&& t.getKey().equals("multiplayer.stopSleeping");
				if (bed || leave) {
					button.visible = false;
					button.active = false;
				}
			}
		}
	}

	private static void reset() {
		on = false;
		offAt = -1;
	}

	private static void receive(boolean now) {
		if (now) {
			if (!on) {
				since = System.nanoTime();
			}
			on = true;
			offAt = -1;
			heard = ticks;
		} else if (on) {
			on = false;
			offAt = System.nanoTime();
		}
	}

	private static float weight() {
		if (on) {
			return smooth((System.nanoTime() - since) / 5e7f / BLEND);
		}
		if (offAt > 0) {
			float k = 1 - smooth((System.nanoTime() - offAt) / 5e7f / BLEND);
			if (k <= 0) {
				offAt = -1;
			}
			return k;
		}
		return 0;
	}

	/** Is the camera out of your head now? (Used to hide the first-person hand.) */
	public static boolean out() {
		return on || offAt > 0;
	}

	/**
	 * Where the camera stands: beside the lying body, a little towards the head so the face is seen, high enough to look down at it,
	 * not far. It does not circle: a still picture of yourself on the floor is easier to look at.
	 */
	private static final double SIDE = 2.1, TOWARDS_HEAD = 0.55, HEIGHT = 1.45;

	/** Your own shot: a camera standing beside your body while you lie, looking down at it. */
	public static Shot shot(Entity entity, Level level, float partialTicks) {
		Minecraft mc = Minecraft.getInstance();
		if (entity == null || entity != mc.player || level == null || !out()) {
			return null;
		}
		float k = weight();
		if (k <= 0) {
			return null;
		}
		Vec3 eye = entity.getEyePosition(partialTicks);
		Vec3 body = entity.position().add(0, 0.3, 0);
		// The body lies along the way the bed faces (the head to it); else along where the player was looking.
		float lie = entity instanceof net.minecraft.world.entity.LivingEntity living && living.getBedOrientation() != null
				? living.getBedOrientation().toYRot() : entity.getYRot();
		double yaw = Math.toRadians(lie);
		Vec3 head = new Vec3(-Math.sin(yaw), 0, Math.cos(yaw));
		Vec3 side = new Vec3(Math.cos(yaw), 0, Math.sin(yaw));
		// Of the two sides take the one with more room (a wall on one side must not push the camera into the body).
		Vec3 far = null;
		double room = -1;
		for (int sign = -1; sign <= 1; sign += 2) {
			Vec3 wanted = body.add(side.scale(SIDE * sign)).add(head.scale(TOWARDS_HEAD)).add(0, HEIGHT, 0);
			HitResult hit = level.clip(new ClipContext(body, wanted, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, entity));
			Vec3 spot = wanted;
			if (hit.getType() != HitResult.Type.MISS) {
				double d = Math.max(0.4, hit.getLocation().distanceTo(body) - 0.25);
				spot = body.add(wanted.subtract(body).normalize().scale(d));
			}
			double free = spot.distanceTo(body);
			if (free > room) {
				room = free;
				far = spot;
			}
		}
		Vec3 look = body.subtract(far);
		float farYaw = (float) Math.toDegrees(Math.atan2(-look.x, look.z));
		float farPitch = (float) Math.toDegrees(Math.atan2(-look.y, Math.hypot(look.x, look.z)));
		float e = smooth(k);
		Vec3 pos = eye.add(far.subtract(eye).scale(e));
		float yRot = entity.getViewYRot(partialTicks);
		float xRot = entity.getViewXRot(partialTicks);
		return new Shot(pos, yRot + e * wrap(farYaw - yRot), xRot + e * (farPitch - xRot));
	}

	private static float wrap(float degrees) {
		degrees %= 360;
		if (degrees >= 180) {
			degrees -= 360;
		}
		if (degrees < -180) {
			degrees += 360;
		}
		return degrees;
	}

	private static float smooth(float t) {
		t = Math.max(0, Math.min(1, t));
		return t * t * (3 - 2 * t);
	}
}
