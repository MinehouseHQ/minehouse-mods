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
	/** Space: no pull and no drag, a ship keeps its speed (it drifts on, like in Outer Wilds) until you brake. */
	public static final double SPACE_DRAG = 1.0;
	/** How far under the ship we look for ground it stands on. */
	private static final double GROUND_PROBE = 0.05;
	/** The Moon pulls about half as hard. */
	public static final double MOON_GRAVITY = 0.01;
	/** Rider feet sit this far under their seat (a player's vehicle attachment). */
	public static final double RIDE_DROP = 0.6;

	private ShipPhysics() {
	}

	/** Where a ship is and how it moves; {@code front} is the way its pilot looks as built, in ship space. */
	/** Outer Wilds: sitting down landed, thrust up must be held this long (1 s) before the engines push at all. */
	public static final int IGNITION_TICKS = 20;

	/** Whether the ship may lift off now: false while the engines light (thrust up held for {@link #IGNITION_TICKS}). */
	static boolean ignite(State s, Controls c, boolean piloted) {
		if (!piloted) {
			s.ignition = 0;
			return false;
		}
		if (s.ignition >= IGNITION_TICKS) {
			return true;
		}
		s.ignition = c.up() ? s.ignition + 1 : 0;
		return s.ignition >= IGNITION_TICKS;
	}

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
		/** Which way the pull is (a unit vector): down, or towards the face of the planet it is over ({@link Planets}). */
		public Vec3 down = new Vec3(0, -1, 0);
		/** In space: no pull, except near a planet, whose nearest face pulls ({@link #pull}). */
		public boolean space;
		/** Which way the ship heads, level, from the way it was built: for landing and for clients without the mod. */
		public float yaw;
		public final int frontX, frontZ;
		/** The ship as a Box3D body, when Box3D is here ({@link ShipBody}); null: {@link #step}'s own simple moving. */
		public ShipBody body;
		/** Ignition (Outer Wilds): ticks thrust up has been held while landed; at {@link #IGNITION_TICKS} the engines
		 * are lit and stay lit until the pilot leaves the helm. */
		public int ignition;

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
			float turnYaw, float turnPitch, float turnRoll, boolean match) {
		public static final Controls NONE = new Controls(false, false, false, false, false, false, 0, 0, 0, false);
		/** Thrust up and nothing else: a ship lifting off the ground. */
		public static final Controls LIFT = new Controls(false, false, false, false, true, false, 0, 0, 0, false);

		/** Without "match velocity" held. */
		public Controls(boolean forward, boolean back, boolean left, boolean right, boolean up, boolean down, float turnYaw, float turnPitch,
				float turnRoll) {
			this(forward, back, left, right, up, down, turnYaw, turnPitch, turnRoll, false);
		}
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
	/**
	 * Auto-roll in the air, as Outer Wilds does in a planet's atmosphere (Timur 01.12: «да сделай»): the ship rolls
	 * about its nose until its belly faces the ground. Only roll, never pitch. Strength: the roll error in degrees (at
	 * most 90) × 0.015 rad/s², weighted by how level the nose is (1 level, 0 straight up or down). Returns degrees a
	 * tick to add to {@link State#spin}'s roll this tick.
	 */
	public static float autoRoll(State s) {
		if (s.space || s.gravity <= 0) {
			return 0;
		}
		Vector3f up = new Vector3f((float) -s.down.x, (float) -s.down.y, (float) -s.down.z);
		float level = 1 - Math.abs(s.dir(s.frontX, 0, s.frontZ).dot(up));
		float err = rollError(s.rot, s, up);
		if (level < 1.0e-3f || err < 0.5f) {
			return 0;
		}
		// Which way: the roll that makes the error smaller.
		float sign = rollError(turned(s.rot, 0, 0, 1, s.frontX, s.frontZ), s, up) < err ? 1 : -1;
		return sign * Math.min(err, 90) * 0.015f * level * Mth.RAD_TO_DEG / 400f;
	}

	/** Degrees between the ship's top and the way up, seen along its nose. */
	private static float rollError(Quaternionfc rot, State s, Vector3f up) {
		Vector3f nose = rot.transform(new Vector3f(s.frontX, 0, s.frontZ), new Vector3f());
		Vector3f top = rot.transform(new Vector3f(0, 1, 0), new Vector3f());
		Vector3f flat = new Vector3f(up).sub(new Vector3f(nose).mul(up.dot(nose)));
		if (flat.lengthSquared() < 1.0e-8f) {
			return 0;
		}
		flat.normalize();
		return (float) Math.toDegrees(Math.acos(Mth.clamp(top.dot(flat), -1f, 1f)));
	}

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
	 * ship keeps going, except near a planet ({@link #pull}). Must match the Space mod's Space class.
	 */
	public static void world(State s, String dimension) {
		s.space = "minehouse-space:space".equals(dimension);
		s.gravity = s.space ? 0 : GRAVITY;
		s.drag = s.space ? SPACE_DRAG : DRAG;
		s.down = new Vec3(0, -1, 0);
		pull(s);
	}

	/** In space near a planet: its nearest face pulls, lightly, and the ship handles as over ground. */
	public static void pull(State s) {
		if (!s.space) {
			return;
		}
		Planets.Body near = Planets.near(s.pos);
		Vec3 down = Planets.down(s.pos);
		if (down == null) {
			s.gravity = 0;
			s.drag = SPACE_DRAG;
		} else {
			s.gravity = near.gravity();
			s.drag = DRAG;
			s.down = down;
		}
	}

	/**
	 * The planets in space (Timur 30.11: one scene, «кубические, по-майнкрафтовски»): cubes of real blocks in the
	 * space world, the Space mod's SpaceGenerator makes their ground. Each pulls towards its face nearest the
	 * ship (or player): the face one is over is the ground, whichever of the six it is. Must match the Space mod.
	 */
	public static final class Planets {
		/**
		 * A planet: its middle (a block's middle), half its side to where its ground lies on average, how far over that it
		 * pulls, and how hard (blocks/tick², for ships; players fall {@link #gravity}/{@link #GRAVITY} times as fast as at home).
		 */
		public record Body(String name, double x, double y, double z, int half, double reach, double gravity) {
			/** How far out of the cube p is, along the face it is over (negative inside). */
			public double over(Vec3 p) {
				return Math.max(Math.abs(p.x - x), Math.max(Math.abs(p.y - y), Math.abs(p.z - z))) - half;
			}

			/** The face p is over. */
			public int face(Vec3 p) {
				return Cube.faceOut(p.x - x, p.y - y, p.z - z);
			}
		}

		public static final Body MOON = new Body("moon", 700.5, 60.5, -1100.5, 64, 90, MOON_GRAVITY);
		/**
		 * The Sand Glasses (Timur 01.12, planets with a schedule): two small planets one over the other, sand pours from
		 * one to the other and back every half cycle (SandGlass in the Space mod).
		 */
		public static final Body GLASS_UP = new Body("glass_up", 1300.5, 140.5, -1100.5, 16, 34, 0.012);
		public static final Body GLASS_DOWN = new Body("glass_down", 1300.5, 40.5, -1100.5, 16, 34, 0.012);
		/** The Forge: small and heavy, basalt and magma, with geysers that blow on a schedule (Geysers in the Space mod). */
		public static final Body FORGE = new Body("forge", 1000.5, 60.5, -700.5, 20, 45, 0.035);
		public static final java.util.List<Body> ALL = java.util.List.of(MOON, GLASS_UP, GLASS_DOWN, FORGE);

		private Planets() {
		}

		/** The planet p is in reach of, or null. */
		public static Body near(Vec3 p) {
			Body best = null;
			double bestOver = Double.MAX_VALUE;
			for (Body b : ALL) {
				double over = b.over(p);
				if (over < b.reach && over < bestOver) {
					best = b;
					bestOver = over;
				}
			}
			return best;
		}

		/** Which way is down at p: into the nearest face of the planet it is near, or null out in space. */
		public static Vec3 down(Vec3 p) {
			Body b = near(p);
			if (b == null) {
				return null;
			}
			Vector3f n = Cube.n(b.face(p));
			return new Vec3(-n.x, -n.y, -n.z);
		}
	}

	/**
	 * The six faces of a cube planet: face f's frame is its x along {@link #u}, its up along {@link #n} (out of
	 * the cube), its z along {@link #v}, in space's frame.
	 */
	public static final class Cube {
		/** Out of each face: +y (the top), +x, +z, −x, −z, −y. */
		private static final int[][] N = { { 0, 1, 0 }, { 1, 0, 0 }, { 0, 0, 1 }, { -1, 0, 0 }, { 0, 0, -1 }, { 0, -1, 0 } };
		private static final int[][] U = { { 1, 0, 0 }, { 0, 0, -1 }, { 1, 0, 0 }, { 0, 0, 1 }, { -1, 0, 0 }, { 1, 0, 0 } };

		private Cube() {
		}

		public static Vector3f n(int f) {
			return new Vector3f(N[f][0], N[f][1], N[f][2]);
		}

		public static Vector3f u(int f) {
			return new Vector3f(U[f][0], U[f][1], U[f][2]);
		}

		public static Vector3f v(int f) {
			return u(f).cross(n(f));
		}

		/** The face whose out is {@code x, y, z}'s biggest axis. */
		public static int faceOut(double x, double y, double z) {
			double ax = Math.abs(x), ay = Math.abs(y), az = Math.abs(z);
			if (ay >= ax && ay >= az) {
				return y >= 0 ? 0 : 5;
			}
			if (ax >= az) {
				return x >= 0 ? 1 : 3;
			}
			return z >= 0 ? 2 : 4;
		}

		/** Turns face f's frame (x, up, z) into space's. */
		public static Quaternionf toCube(int f) {
			Vector3f u = u(f), n = n(f), v = v(f);
			return new org.joml.Matrix3f(u.x, u.y, u.z, n.x, n.y, n.z, v.x, v.y, v.z).getNormalizedRotation(new Quaternionf());
		}
	}

	/**
	 * One tick by Box3D when the ship has a {@link State#body} (Timur 30.11: real physics), else by
	 * {@link #step(State, Controls, boolean, double, Fits)}.
	 */
	public static void step(State s, Controls c, boolean piloted, double power, Fits fits, ShipBody.Terrain terrain) {
		if (s.body == null || terrain == null) {
			step(s, c, piloted, power, fits);
			return;
		}
		pull(s);
		s.body.step(s, piloted ? c : Controls.NONE, piloted, power, terrain);
	}

	/** One tick. {@code piloted}: someone is at the helm (without them the ship drifts to a stop). */
	public static void step(State s, Controls c, boolean piloted, double power, Fits fits) {
		double accel = ACCEL * power;
		pull(s);
		if (!piloted) {
			c = Controls.NONE;
		}
		// Standing on the ground (Timur 30.11, like Outer Wilds: «чтобы взлетел, надо зажать пробел»): the ship
		// sits on it and goes nowhere, whatever else is pressed, until thrust up lifts it off.
		// Only on its belly (Outer Wilds): upside down or on its side every thruster and turn works.
		Vector3f belly = s.dir(0, 1, 0);
		boolean grounded = s.gravity > 0 && s.velocity.dot(s.down) >= -1.0e-3 && -(belly.x * s.down.x + belly.y * s.down.y + belly.z * s.down.z) > 0.7
				&& !fits.fits(s.pos.add(s.down.scale(GROUND_PROBE)), s.rot);
		boolean lit = ignite(s, c, piloted);
		if (grounded && (!c.up() || !lit)) {
			s.velocity = Vec3.ZERO;
			s.spin.zero();
			return;
		}
		if (grounded) {
			// Lifting off: only straight up, no sliding or turning on the ground (Timur 01.12: «на земле нажать
			// вперёд назад влево вправо» moved it).
			c = Controls.LIFT;
		}

		// Turn: the ship's turning follows the mouse, with weight.
		float maxSpin = maxSpin(power), follow = spinFollow(power);
		s.spin.x += (Mth.clamp(c.turnYaw(), -maxSpin, maxSpin) - s.spin.x) * follow;
		s.spin.y += (Mth.clamp(c.turnPitch(), -maxSpin, maxSpin) - s.spin.y) * follow;
		s.spin.z += (Mth.clamp(c.turnRoll(), -maxSpin, maxSpin) - s.spin.z) * follow + (piloted ? autoRoll(s) : 0);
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
		Vec3 v = s.velocity.scale(piloted ? s.drag : s.gravity == 0 ? s.drag : 0.8).add(thrust.x + s.down.x * s.gravity,
				thrust.y + s.down.y * s.gravity, thrust.z + s.down.z * s.gravity);
		if (c.match()) {
			// "Match velocity" (Outer Wilds): the thrusters brake the ship to a stop against the planet (or space)
			// as hard as they can, on top of whatever else is pressed.
			double brake = accel * 1.5;
			v = v.length() <= brake ? Vec3.ZERO : v.subtract(v.normalize().scale(brake));
		}
		double max = maxSpeed(power);
		if (v.length() > max) {
			v = v.normalize().scale(max);
		}
		if (v.lengthSqr() < 1.0e-5) {
			v = Vec3.ZERO;
		}
		s.velocity = v;
		move(s, s.rot, fits);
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
