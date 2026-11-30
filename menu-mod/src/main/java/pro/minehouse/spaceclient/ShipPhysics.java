package pro.minehouse.spaceclient;

import org.joml.Quaternionf;
import org.joml.Vector3f;

import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * How a ship flies, one tick at a time. The pilot's client runs the very same steps to move the ship
 * at once (like a vanilla boat) and the server checks what it sends (Ship.control); with no
 * client mod driving it the server runs them itself. Must stay the same as
 * pro.minehouse.space.ShipPhysics in the Space mod (mods/space-mod).
 *
 * <p>Turns: {@link State#yaw} about the vertical, clockwise from above; {@link State#pitch} noses
 * down (like a player's look, positive is down); {@link State#roll} lowers the right side. The pilot
 * pitches by looking up and down, rolls with the mouse while holding R, and a roll turns the ship
 * the way it leans.
 */
public final class ShipPhysics {
	/** Blocks/tick² of thrust at power 1 (one engine per Assembly.BLOCKS_PER_ENGINE blocks). */
	public static final double ACCEL = 0.02;
	public static final double DRAG = 0.92;
	public static final float TURN = 2.5f;
	public static final float MAX_PITCH = 30f;
	public static final float MAX_ROLL = 50f;
	/** Degrees a tick of turn at full roll. */
	public static final float ROLL_TURN = 3f;
	/** Rider feet sit this far under their seat (a player's vehicle attachment). */
	public static final double RIDE_DROP = 0.6;

	private ShipPhysics() {
	}

	/** Where a ship is and how it moves; {@code front} is the way its pilot looks at yaw 0, in ship space. */
	public static class State {
		public Vec3 pos;
		public Vec3 velocity = Vec3.ZERO;
		public float yaw;
		public float turning;
		public float pitch;
		public float roll;
		/** Where the roll is heading: the mouse sets it while R is held, it eases back to level after. */
		public float rollTarget;
		public final int frontX, frontZ;

		public State(Vec3 pos, float yaw, int frontX, int frontZ) {
			this.pos = pos;
			this.yaw = yaw;
			this.frontX = frontX;
			this.frontZ = frontZ;
		}

		public Quaternionf orientation() {
			return ShipPhysics.orientation(yaw, pitch, roll, frontX, frontZ);
		}

		/** A point of ship space (from the helm's floor, unturned) in the world. */
		public Vec3 toWorld(Vec3 shipSpace) {
			Vector3f v = orientation().transform(new Vector3f((float) shipSpace.x, (float) shipSpace.y, (float) shipSpace.z));
			return pos.add(v.x, v.y, v.z);
		}
	}

	/** The pilot's keys and look this tick. {@code rollInput}: degrees of roll the mouse asked for. */
	public record Controls(boolean forward, boolean back, boolean left, boolean right, boolean up, boolean down,
			float lookPitch, float rollInput, boolean rollHeld) {
		public static final Controls NONE = new Controls(false, false, false, false, false, false, 0, 0, false);
	}

	/** Whether every block of the ship would be in free space at {@code at}, turned {@code orientation}. */
	public interface Fits {
		boolean fits(Vec3 at, Quaternionf orientation);
	}

	/**
	 * Ship space to the world's turn: roll about the ship's front, then pitch about its side, then yaw
	 * about the vertical.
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

	public static double maxHorizontal(double power) {
		return 0.5 + 0.25 * power;
	}

	public static double maxVertical(double power) {
		return 0.3 + 0.1 * power;
	}

	/** One tick. {@code piloted}: someone is at the helm (without them the ship drifts to a stop and levels out). */
	public static void step(State s, Controls c, boolean piloted, double power, Fits fits) {
		double accel = ACCEL * power;
		double maxH = maxHorizontal(power);
		double maxV = maxVertical(power);
		if (!piloted) {
			c = Controls.NONE;
		}

		// Turn: A/D, and the way the ship leans.
		float turnTo = ((c.right() ? 1 : 0) - (c.left() ? 1 : 0)) * TURN + Mth.sin(s.roll * Mth.DEG_TO_RAD) * ROLL_TURN;
		s.turning += (turnTo - s.turning) * 0.3f;
		if (Math.abs(s.turning) < 0.01f) {
			s.turning = 0;
		}
		if (c.rollHeld()) {
			s.rollTarget = Mth.clamp(s.rollTarget + c.rollInput(), -MAX_ROLL, MAX_ROLL);
		} else {
			s.rollTarget *= 0.85f;
			if (Math.abs(s.rollTarget) < 0.05f) {
				s.rollTarget = 0;
			}
		}
		float pitchTo = Mth.clamp(c.lookPitch(), -MAX_PITCH, MAX_PITCH);
		float pitch = ease(s.pitch, pitchTo, 0.15f);
		float roll = ease(s.roll, s.rollTarget, 0.35f);
		float yaw = Mth.wrapDegrees(s.yaw + s.turning);
		if (yaw != s.yaw || pitch != s.pitch || roll != s.roll) {
			if (fits.fits(s.pos, orientation(yaw, pitch, roll, s.frontX, s.frontZ))) {
				s.yaw = yaw;
				s.pitch = pitch;
				s.roll = roll;
			} else if (yaw != s.yaw && fits.fits(s.pos, orientation(yaw, s.pitch, s.roll, s.frontX, s.frontZ))) {
				s.yaw = yaw;
				s.rollTarget = s.roll;
			} else {
				s.turning = 0;
				s.rollTarget = s.roll;
			}
		}

		// Thrust along the nose, so a pitched ship climbs or dives.
		Quaternionf q = s.orientation();
		Vector3f nose = q.transform(new Vector3f(s.frontX, 0, s.frontZ));
		double push = (c.forward() ? 1 : 0) - (c.back() ? 1 : 0);
		double lift = (c.up() ? 1 : 0) - (c.down() ? 1 : 0);
		Vec3 v = s.velocity.scale(piloted ? DRAG : 0.8)
				.add(nose.x * push * accel, nose.y * push * accel, nose.z * push * accel)
				.add(0, lift * accel * 0.8, 0);
		Vec3 flat = new Vec3(v.x, 0, v.z);
		if (flat.length() > maxH) {
			flat = flat.normalize().scale(maxH);
		}
		double maxY = maxV + maxH * Math.abs(nose.y);
		v = new Vec3(flat.x, Mth.clamp(v.y, -maxY, maxY), flat.z);
		if (v.lengthSqr() < 1.0e-5) {
			v = Vec3.ZERO;
		}
		s.velocity = v;
		move(s, q, fits);
	}

	private static float ease(float from, float to, float rate) {
		float next = from + (to - from) * rate;
		return Math.abs(to - next) < 0.05f ? to : next;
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
