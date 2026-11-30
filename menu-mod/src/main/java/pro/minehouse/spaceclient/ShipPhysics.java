package pro.minehouse.spaceclient;

import org.joml.Quaternionf;
import org.joml.Quaternionfc;
import org.joml.Vector3f;

import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * How a ship flies, one tick at a time. The pilot's client runs the very same steps to move the ship
 * at once (like a vanilla boat) and the server checks what it sends (Ship.control); with no
 * client mod driving it the server runs them itself. Must stay the same as
 * pro.minehouse.space.ShipPhysics in the Space mod (mods/space-mod).
 *
 * <p>A ship turns freely about all three of its own axes, all the way round (Timur 30.11: like a
 * spaceship, no limits, with weight): the mouse turns its nose left and right and up and down, and
 * with R held the mouse rolls it. The pilot's view turns with it. W/S push along the nose, A/D along its right
 * side, jump and sprint along its top. The planet pulls it down ({@link State#gravity}): it
 * falls unless its engines hold it up.
 *
 * <p>Turns: {@link State#rot} takes ship space (from the helm's floor, as built) to the world. In
 * ship space the front is ({@link State#frontX}, 0, {@link State#frontZ}): yaw turns about the ship's
 * top (positive: clockwise seen from above, like a player's yaw), pitch about its side (positive:
 * nose down, like a player's look), roll about its front (positive: right side down).
 */
public final class ShipPhysics {
	/** Blocks/tick² of thrust at power 1 (one engine per Assembly.BLOCKS_PER_ENGINE blocks). */
	public static final double ACCEL = 0.08;
	/** Timur 30.11: much faster, so it keeps its speed longer too. */
	public static final double DRAG = 0.96;
	/** The planet's pull, blocks/tick² (Timur 30.11: a ship must not just hang in the air). Space will have none. */
	public static final double GRAVITY = 0.02;
	/** Space: no pull, and a ship keeps its speed far longer (it drifts on, like in Outer Wilds). */
	public static final double SPACE_DRAG = 0.992;
	/** The Moon pulls about half as hard. */
	public static final double MOON_GRAVITY = 0.01;
	/** The Moon wraps round every this many blocks. */
	public static final int MOON_SIZE = 512;
	/** Rider feet sit this far under their seat (a player's vehicle attachment). */
	public static final double RIDE_DROP = 0.6;

	private ShipPhysics() {
	}

	/** Where a ship is and how it moves; {@code front} is the way its pilot looks as built, in ship space. */
	public static class State {
		public Vec3 pos;
		public Vec3 velocity = Vec3.ZERO;
		/** Ship space to the world. Change it with {@link #turnTo}, which keeps {@link #yaw} up to date. */
		public final Quaternionf rot = new Quaternionf();
		/** How fast it turns now, degrees a tick about its own top (x), side (y) and front (z). */
		public final Vector3f spin = new Vector3f();
		/** How hard the world pulls it down, blocks/tick². */
		public double gravity = GRAVITY;
		/** How much of its speed it keeps each tick while piloted. */
		public double drag = DRAG;
		/** The world wraps round every this many blocks along x and z (the Moon), or 0. */
		public int wrap;
		/** Which way the ship heads, level, from the way it was built: for landing and for clients without the mod. */
		public float yaw;
		public final int frontX, frontZ;

		public State(Vec3 pos, float yaw, int frontX, int frontZ) {
			this.pos = pos;
			this.frontX = frontX;
			this.frontZ = frontZ;
			turnTo(new Quaternionf().rotationY(-yaw * Mth.DEG_TO_RAD));
		}

		public Quaternionf orientation() {
			return new Quaternionf(rot);
		}

		public void turnTo(Quaternionfc q) {
			rot.set(q).normalize();
			yaw = heading(rot, frontX, frontZ);
		}

		/** A point of ship space (from the helm's floor, unturned) in the world. */
		public Vec3 toWorld(Vec3 shipSpace) {
			Vector3f v = rot.transform(new Vector3f((float) shipSpace.x, (float) shipSpace.y, (float) shipSpace.z));
			return pos.add(v.x, v.y, v.z);
		}

		/** A direction of ship space in the world. */
		public Vector3f dir(float x, float y, float z) {
			return rot.transform(new Vector3f(x, y, z));
		}
	}

	/**
	 * The pilot's keys this tick, and how far the mouse asked to turn the ship, in degrees: about its
	 * top ({@code turnYaw}, positive to the right), its side ({@code turnPitch}, positive nose down)
	 * and its front ({@code turnRoll}, positive right side down).
	 */
	public record Controls(boolean forward, boolean back, boolean left, boolean right, boolean up, boolean down,
			float turnYaw, float turnPitch, float turnRoll) {
		public static final Controls NONE = new Controls(false, false, false, false, false, false, 0, 0, 0);
	}

	/** Which way the nose points, level, as a player's yaw (0 south, 90 west). */
	public static float noseYaw(float yaw, int frontX, int frontZ) {
		return Mth.wrapDegrees((float) Math.toDegrees(Math.atan2(-frontX, frontZ)) + yaw);
	}

	/**
	 * How far {@code q} turned the ship about the vertical, from the way it was built: from where its
	 * nose points, or, when the nose points up or down, from where its right side points.
	 */
	public static float heading(Quaternionfc q, int frontX, int frontZ) {
		Vector3f nose = q.transform(new Vector3f(frontX, 0, frontZ), new Vector3f());
		Vector3f right = q.transform(new Vector3f(-frontZ, 0, frontX), new Vector3f());
		double noseFlat = nose.x * nose.x + nose.z * nose.z;
		double rightFlat = right.x * right.x + right.z * right.z;
		double built = Math.atan2(-frontX, frontZ);
		double now;
		if (noseFlat >= rightFlat * 0.25) {
			now = Math.atan2(-nose.x, nose.z);
		} else {
			// The right side's heading, a quarter turn back to the nose.
			now = Math.atan2(-right.x, right.z) - Math.PI / 2;
		}
		return Mth.wrapDegrees((float) Math.toDegrees(now - built));
	}

	/** Whether every block of the ship would be in free space at {@code at}, turned {@code orientation}. */
	public interface Fits {
		boolean fits(Vec3 at, Quaternionf orientation);
	}

	/**
	 * The ship level, turned {@code yaw} about the vertical, then pitched about its side and rolled
	 * about its front (for tests and the demo).
	 */
	public static Quaternionf orientation(float yaw, float pitch, float roll, int frontX, int frontZ) {
		Quaternionf q = new Quaternionf().rotateY(-yaw * Mth.DEG_TO_RAD);
		if (pitch != 0) {
			// up × front: turning the front about it by a positive angle takes it down.
			q.rotateAxis(pitch * Mth.DEG_TO_RAD, frontZ, 0, -frontX);
		}
		if (roll != 0) {
			// About the front: the top goes to the right, the right side down.
			q.rotateAxis(roll * Mth.DEG_TO_RAD, frontX, 0, frontZ);
		}
		return q;
	}

	/** {@code q} turned by {@code yaw}, {@code pitch} and {@code roll} degrees about the ship's own axes. */
	public static Quaternionf turned(Quaternionfc q, float yaw, float pitch, float roll, int frontX, int frontZ) {
		Quaternionf next = new Quaternionf(q);
		if (yaw != 0) {
			next.rotateAxis(-yaw * Mth.DEG_TO_RAD, 0, 1, 0);
		}
		if (pitch != 0) {
			next.rotateAxis(pitch * Mth.DEG_TO_RAD, frontZ, 0, -frontX);
		}
		if (roll != 0) {
			next.rotateAxis(roll * Mth.DEG_TO_RAD, frontX, 0, frontZ);
		}
		return next.normalize();
	}

	/** The fastest a ship flies, blocks a tick (power 1: 45 blocks a second, power 3: 75). */
	public static double maxSpeed(double power) {
		return 1.5 + 0.75 * power;
	}

	/** The fastest a ship turns about any of its axes, degrees a tick: a heavy ship (low power) turns slower. */
	public static float maxSpin(double power) {
		return (float) (4 + 2 * power);
	}

	/**
	 * How much of the way to the mouse's turn the ship's turning gets each tick (Timur 30.11: turns
	 * need weight and inertia): it speeds up into a turn and keeps turning a little after the mouse
	 * stops, a heavy ship more.
	 */
	public static float spinFollow(double power) {
		return (float) (0.06 + 0.04 * power);
	}

	/**
	 * Sets how the world {@code dimension} (its id) treats ships: space has no pull and little drag, so a
	 * ship keeps going; the Moon pulls lightly and wraps round. Must match the Space mod's Space class.
	 */
	public static void world(State s, String dimension) {
		switch (dimension) {
			case "minehouse-space:space" -> {
				s.gravity = 0;
				s.drag = SPACE_DRAG;
				s.wrap = 0;
			}
			case "minehouse-space:moon" -> {
				s.gravity = MOON_GRAVITY;
				s.drag = DRAG;
				s.wrap = MOON_SIZE;
			}
			default -> {
				s.gravity = GRAVITY;
				s.drag = DRAG;
				s.wrap = 0;
			}
		}
	}

	/** A position brought back onto the wrapping world: −wrap/2 .. wrap/2 along x and z. */
	public static Vec3 wrapped(Vec3 p, int wrap) {
		if (wrap <= 0) {
			return p;
		}
		return new Vec3(p.x - wrap * Math.floor(p.x / wrap + 0.5), p.y, p.z - wrap * Math.floor(p.z / wrap + 0.5));
	}

	/** One tick. {@code piloted}: someone is at the helm (without them the ship drifts to a stop). */
	public static void step(State s, Controls c, boolean piloted, double power, Fits fits) {
		double accel = ACCEL * power;
		if (!piloted) {
			c = Controls.NONE;
		}

		// Turn: the ship's turning follows the mouse, with weight.
		float maxSpin = maxSpin(power), follow = spinFollow(power);
		s.spin.x += (Mth.clamp(c.turnYaw(), -maxSpin, maxSpin) - s.spin.x) * follow;
		s.spin.y += (Mth.clamp(c.turnPitch(), -maxSpin, maxSpin) - s.spin.y) * follow;
		s.spin.z += (Mth.clamp(c.turnRoll(), -maxSpin, maxSpin) - s.spin.z) * follow;
		if (s.spin.lengthSquared() < 1.0e-4f) {
			s.spin.zero();
		} else {
			Quaternionf next = turned(s.rot, s.spin.x, s.spin.y, s.spin.z, s.frontX, s.frontZ);
			if (fits.fits(s.pos, next)) {
				s.turnTo(next);
			} else {
				s.spin.zero();
			}
		}

		// Thrust along the ship's own axes.
		Vector3f nose = s.dir(s.frontX, 0, s.frontZ);
		Vector3f right = s.dir(-s.frontZ, 0, s.frontX);
		Vector3f top = s.dir(0, 1, 0);
		float push = (c.forward() ? 1 : 0) - (c.back() ? 1 : 0);
		float slide = ((c.right() ? 1 : 0) - (c.left() ? 1 : 0)) * 0.7f;
		float lift = ((c.up() ? 1 : 0) - (c.down() ? 1 : 0)) * 0.8f;
		Vector3f thrust = nose.mul(push).add(right.mul(slide)).add(top.mul(lift)).mul((float) accel);
		// Gravity pulls it down: holding height takes thrust up (jump), like a real ship.
		Vec3 v = s.velocity.scale(piloted ? s.drag : s.gravity == 0 ? s.drag : 0.8).add(thrust.x, thrust.y - s.gravity, thrust.z);
		double max = maxSpeed(power);
		if (v.length() > max) {
			v = v.normalize().scale(max);
		}
		if (v.lengthSqr() < 1.0e-5) {
			v = Vec3.ZERO;
		}
		s.velocity = v;
		move(s, s.rot, fits);
		s.pos = wrapped(s.pos, s.wrap);
	}

	/** Moves along the velocity one axis at a time, stopping at whatever is in the way. */
	private static void move(State s, Quaternionf q, Fits fits) {
		if (s.velocity == Vec3.ZERO) {
			return;
		}
		double vx = s.velocity.x, vy = s.velocity.y, vz = s.velocity.z;
		if (vy != 0 && fits.fits(s.pos.add(0, vy, 0), q)) {
			s.pos = s.pos.add(0, vy, 0);
		} else {
			vy = 0;
		}
		if (vx != 0 && fits.fits(s.pos.add(vx, 0, 0), q)) {
			s.pos = s.pos.add(vx, 0, 0);
		} else {
			vx = 0;
		}
		if (vz != 0 && fits.fits(s.pos.add(0, 0, vz), q)) {
			s.pos = s.pos.add(0, 0, vz);
		} else {
			vz = 0;
		}
		s.velocity = new Vec3(vx, vy, vz);
	}
}
