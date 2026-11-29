package pro.minehouse.menu.wardrobe;

import java.util.List;
import java.util.Map;

import java.util.HashMap;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;

import pro.minehouse.wardrobe.AnimationFrames;

/**
 * The client plays cosmetic animations itself, on every player it sees: what each one is doing
 * (walking, sneaking, jumping, swinging...) is worked out from the entity every client tick, with
 * the same rules as the server's Motion, and the clip is picked from the tables the server loads
 * at join ({@link WardrobeNet#animations}). Timelines only the server knows (Luma, End Breach,
 * Iskrik, pets...) still come from it, blended one frame behind ({@link FrameBlend#behind}).
 *
 * <p>{@link #pick} gives a position between two frames, which {@link FrameBlend} draws blended, so
 * the animation runs at the render frame rate instead of in steps.
 */
public final class CosmeticMotion {
	static final List<String> ONE_SHOTS = List.of("hurt", "attack");
	static final Map<String, List<String>> FALLBACK = Map.of(
			"sprint", List.of("sprint", "walk"),
			"sneak_walk", List.of("sneak_walk", "sneak", "walk"),
			"fall", List.of("fall", "jump"),
			"glide", List.of("glide", "fall", "jump"),
			"swim", List.of("swim", "walk"));
	static final double MOVING = 0.025;

	/** Two frames and how far between them: frame {@code a} at t = 0, {@code b} at t = 1. */
	public record Pick(int a, int b, float t) {
		/** Hold the last baked pose until the attachment changes; don't predict across bones. */
		Pick forMount(String id) {
			return KaratMount.onShoulder(id, a) == KaratMount.onShoulder(id, b) ? this : of(a);
		}

		static Pick of(int frame) {
			return new Pick(frame, frame, 0);
		}
	}

	/** One player's state, ticked every client tick (the same rules as the server's Motion.Tracker). */
	static final class Tracker {
		String event = "idle";
		long since = System.currentTimeMillis();
		final long[] shots = {Long.MIN_VALUE / 2, Long.MIN_VALUE / 2};
		private double x;
		private double y;
		private double z;
		private double speed;
		private double dy;
		private int air;
		private boolean swinging;
		private float swing;
		private int hurt;
		long seen;

		Tracker(Player p) {
			this(p.getX(), p.getY(), p.getZ());
		}

		Tracker(double x, double y, double z) {
			this.x = x;
			this.y = y;
			this.z = z;
		}

		void tick(Player p, long now) {
			seen = now;
			double sx = p.getX() - x;
			double sy = p.getY() - y;
			double sz = p.getZ() - z;
			x = p.getX();
			y = p.getY();
			z = p.getZ();
			double step = Math.sqrt(sx * sx + sz * sz);
			if (step > 8 || Math.abs(sy) > 8) {
				step = 0;
				sy = 0;
			}
			speed = speed * 0.5 + step * 0.5;
			dy = dy * 0.5 + sy * 0.5;
			air = p.onGround() || p.onClimbable() || p.isInWater() ? 0 : air + 1;
			String next = state(p);
			if (!next.equals(event)) {
				event = next;
				since = now;
			}
			boolean nowSwinging = p.isSwinging();
			float anim = p.getSwingAnimation(1);
			if (nowSwinging && (!swinging || anim < swing)) {
				shots[ONE_SHOTS.indexOf("attack")] = now;
			}
			swinging = nowSwinging;
			swing = anim;
			if (p.hurtTime > hurt) {
				shots[ONE_SHOTS.indexOf("hurt")] = now;
			}
			hurt = p.hurtTime;
		}

		private String state(Player p) {
			if (p.isPassenger()) {
				return "ride";
			}
			if (p.isFallFlying()) {
				return "glide";
			}
			if (p.isSwimming() || p.getPose() == Pose.SWIMMING || (p.isInWater() && !p.onGround())) {
				return "swim";
			}
			if (air >= 2) {
				return dy > 0.01 ? "jump" : dy < -0.08 ? "fall" : event.equals("fall") ? "fall" : "jump";
			}
			boolean moving = speed > MOVING;
			if (p.isCrouching()) {
				return moving ? "sneak_walk" : "sneak";
			}
			if (moving) {
				return p.isSprinting() ? "sprint" : "walk";
			}
			return "idle";
		}
	}

	/** Entity id → what that player is doing. The local player's tracker is {@link #self}. */
	private static final Map<Integer, Tracker> trackers = new HashMap<>();
	private static Tracker self;
	private static int selfId = Integer.MIN_VALUE;
	/** A placeholder for tests and the menu: nothing happens, idle plays. */
	private static final Tracker IDLE = new Tracker(0, 0, 0);

	private CosmeticMotion() {
	}

	private static final Pick HIDDEN = Pick.of(-1);

	static void reset() {
		trackers.clear();
		self = null;
		selfId = Integer.MIN_VALUE;
	}

	static boolean draw(Pick pick) {
		return pick != HIDDEN;
	}

	static Pick luma(int entity, WardrobeNet.Item item, boolean fitting) {
		var pose = WardrobeNet.luma;
		if (item == null || !item.crownLuma() || pose == null || pose.entityId() != entity) return null;
		int frame = fitting && pose.fitting() >= 0 ? pose.fitting() : pose.worn();
		if (frame < 0) return fitting ? null : HIDDEN;
		// Server-picked frames, blended one frame behind like the other worn slots.
		return FrameBlend.behind("luma/" + entity + (fitting ? "/fitting" : ""), frame, item.fps());
	}

	/** Whether the client picks this cosmetic's frames itself (the server sent its clips at join). */
	static boolean clientPlays(WardrobeNet.Item item) {
		return item != null && WardrobeNet.animations.containsKey(item.id()) && !item.specialTimeline() && !item.crownLuma()
				&& !"pet".equals(item.slot()) && (item.frames() > 1 || item.reacts());
	}

	static Pick worn(int entity, WardrobeNet.Item item, boolean fitting) {
		if (item == null) return null;
		Pick luma = luma(entity, item, fitting);
		if (luma != null) return luma;
		String id = item.id();
		AnimationFrames snapshot = WardrobeNet.animation;
		if (fitting && item.crownLuma() && snapshot != null
				&& snapshot.entityId() == entity && id.equals(snapshot.hat().cosmetic()) && snapshot.hat().index() >= 0) {
			return Pick.of(snapshot.hat().index());
		}
		if (fitting || snapshot == null) {
			if (item.specialTimeline()) return Pick.of(item.frame());
			return pick(item, fitting);
		}
		if (item.frames() <= 1 && !item.reacts()) return null;
		if (snapshot.entityId() != entity) return HIDDEN;
		AnimationFrames.Frame frame = switch (item.slot()) {
			case "hat" -> snapshot.hat();
			case "backpack" -> snapshot.backpack();
			case "belt" -> snapshot.belt();
			default -> AnimationFrames.Frame.NONE;
		};
		// The server still says whether it is shown (a glider, a private try-on...).
		if (frame.index() < 0 || !frame.cosmetic().equals(id)) return HIDDEN;
		if (clientPlays(item)) return pick(item, false);
		// A timeline only the server knows: its frames, blended one frame behind, never ahead of them.
		return FrameBlend.behind("self/" + entity + "/" + item.slot() + "/" + id, frame.index(), item.fps());
	}

	/** Every client tick: what each player in sight is doing. */
	static void tick(Minecraft mc) {
		if (mc.player == null || mc.level == null) {
			reset();
			return;
		}
		long now = System.currentTimeMillis();
		if (self == null || selfId != mc.player.getId()) {
			self = new Tracker(mc.player);
			selfId = mc.player.getId();
		}
		self.tick(mc.player, now);
		for (Player p : mc.level.players()) {
			if (p == mc.player) continue;
			trackers.computeIfAbsent(p.getId(), id -> new Tracker(p)).tick(p, now);
		}
		// Players out of sight for a while are forgotten.
		trackers.values().removeIf(t -> now - t.seen > 5000);
	}

	/** Where in its animation a cosmetic is on you now; {@code idleOnly}: in the wardrobe, which shows the idle loop. */
	static Pick pick(WardrobeNet.Item item, boolean idleOnly) {
		return pick(self == null ? IDLE : self, item, idleOnly);
	}

	/** Where a cosmetic worn by another player is, played by this client from what it sees them doing. */
	static Pick play(int entity, WardrobeNet.Item item) {
		Tracker t = trackers.get(entity);
		if (t == null && entity == selfId) t = self;
		return pick(t == null ? IDLE : t, item, false);
	}

	private static Pick pick(Tracker t, WardrobeNet.Item item, boolean idleOnly) {
		if (item == null || item.frames() <= 1 && !item.reacts()) {
			return null;
		}
		long now = System.currentTimeMillis();
		if (!idleOnly && item.reacts()) {
			for (int i = 0; i < ONE_SHOTS.size(); i++) {
				WardrobeNet.Clip shot = item.clips().get(ONE_SHOTS.get(i));
				if (shot != null && now - t.shots[i] < 1000L * shot.frames() / item.fps()) {
					return at(shot, now - t.shots[i], item.fps());
				}
			}
			for (String e : FALLBACK.getOrDefault(t.event, List.of(t.event))) {
				WardrobeNet.Clip clip = item.clips().get(e);
				if (clip != null && !e.equals("idle")) {
					return at(clip, now - t.since, item.fps());
				}
			}
		}
		return at(item.idle(), now, item.fps());
	}

	/** The position {@code millis} into a clip. */
	static Pick at(WardrobeNet.Clip clip, long millis, int fps) {
		double p = Math.max(0, millis) * fps / 1000.0;
		if (clip.loop()) {
			p = p % clip.frames();
		} else if (p >= clip.frames() - 1) {
			return Pick.of(clip.start() + clip.frames() - 1);
		}
		int a = clip.start() + (int) p;
		return new Pick(a, clip.next(a), (float) (p - Math.floor(p)));
	}
}
