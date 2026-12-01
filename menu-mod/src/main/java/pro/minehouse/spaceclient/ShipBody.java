package pro.minehouse.spaceclient;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

import org.joml.Quaternionf;
import org.joml.Vector3f;

import net.minecraft.core.SectionPos;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * A ship as a Box3D rigid body (Timur 30.11: «корабль должен реалистично взаимодействовать с физикой
 * используя box3d»): its blocks are boxes of one dynamic body, the blocks of the world around it are static
 * boxes, and Box3D moves it, with weight, bumps, sliding and tipping over, instead of {@link ShipPhysics}' own
 * steps. Its engines push it ({@link #step}); gravity pulls it towards the ground (or the planet's face). Each
 * ship has a Box3D world of its own: ships don't hit each other yet. Must stay the same as
 * pro.minehouse.space.ShipBody in the Space mod (mods/space-mod); here the pilot's client runs it.
 */
public final class ShipBody implements AutoCloseable {
	/** Ticks a second: Box3D works in seconds, the game in ticks. */
	private static final float TPS = 20f;
	private static final int SUB_STEPS = 4;
	/** World blocks around the ship that Box3D gets, beyond the ship's box and where it goes this tick. */
	private static final int MARGIN = 3;
	/** How often a section that was not loaded is tried again. */
	private static final int RETRY = 10;
	/** Every so far from the ground body's middle, the ground is laid again around the ship (floats stay exact). */
	private static final double REANCHOR = 512;
	private static final float FRICTION = 0.6f, RESTITUTION = 0.05f;
	/**
	 * The ship's boxes are this much narrower on each side than its blocks (not lower): a ship built into the
	 * ground (its glue took a layer of it) sits in a pit that fits it exactly, and with sides flush against the pit's
	 * walls the least tilt wedged it there, so thrust up could not lift it out.
	 */
	private static final float SKIN = 0.03f;

	/** The world's blocks, for Box3D. */
	public interface Terrain {
		/**
		 * The solid parts of the block at (x, y, z), as boxes from its corner (0 to 1), into {@code out}. False when
		 * the block is not loaded and must count as solid.
		 */
		boolean boxes(int x, int y, int z, List<AABB> out);

		/** Which world this is: a new one lays the ground again. */
		String world();
	}

	private final int world;
	private final long body;
	/** The ship's box in its own space (from its parts). */
	private final AABB local;
	private long ground;
	private double ax, ay, az;
	private String groundWorld;
	private final Map<Long, Section> sections = new HashMap<>();
	private long ticks;
	/** Where Box3D last left the ship: anything else moved it (a correction, a jump to another face). */
	private Vec3 lastPos;
	private final Quaternionf lastRot = new Quaternionf();
	private Vec3 lastVelocity = Vec3.ZERO;
	private final Vector3f lastSpin = new Vector3f();
	private boolean closed;

	private static final class Section {
		long built;
		/** {@link #CLOCK} when it was read. */
		long stamp;
		boolean unloaded;
		final List<Long> shapes = new ArrayList<>();
	}

	/** Bodies alive: blocks changing are noted only while there are some. */
	private static final java.util.concurrent.atomic.AtomicInteger LIVE = new java.util.concurrent.atomic.AtomicInteger();
	private static final java.util.concurrent.atomic.AtomicLong CLOCK = new java.util.concurrent.atomic.AtomicLong();
	/** World, then section: {@link #CLOCK} when a block in it last changed. */
	private static final Map<String, Map<Long, Long>> CHANGED = new java.util.concurrent.ConcurrentHashMap<>();

	/** A block changed (LevelChunk.setBlockState): ships near it read its section again. */
	public static void changed(String world, int x, int y, int z) {
		if (LIVE.get() > 0) {
			CHANGED.computeIfAbsent(world, k -> new java.util.concurrent.ConcurrentHashMap<>())
					.put(SectionPos.asLong(x >> 4, y >> 4, z >> 4), CLOCK.incrementAndGet());
		}
	}

	/**
	 * {@code parts}: the ship's blocks, x y z triples in ship space (a block's middle is x, y + 0.5, z, as
	 * {@link ShipPhysics.Fits} has them).
	 */
	public ShipBody(ShipPhysics.State s, int[] parts) {
		world = Box3D.worldCreate();
		body = Box3D.bodyCreate(world, 2, s.pos.x, s.pos.y, s.pos.z, s.rot.x, s.rot.y, s.rot.z, s.rot.w);
		Box3D.bodySetBullet(body, true);
		// Runs along x of each row, one box each: far fewer boxes for Box3D than one a block.
		Map<Long, List<Integer>> rows = new HashMap<>();
		double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, minZ = Double.MAX_VALUE;
		double maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE, maxZ = -Double.MAX_VALUE;
		for (int i = 0; i + 2 < parts.length; i += 3) {
			int x = parts[i], y = parts[i + 1], z = parts[i + 2];
			rows.computeIfAbsent(((long) y << 32) | (z & 0xFFFFFFFFL), k -> new ArrayList<>()).add(x);
			minX = Math.min(minX, x - 0.5);
			maxX = Math.max(maxX, x + 0.5);
			minY = Math.min(minY, y);
			maxY = Math.max(maxY, y + 1);
			minZ = Math.min(minZ, z - 0.5);
			maxZ = Math.max(maxZ, z + 0.5);
		}
		local = parts.length < 3 ? new AABB(-0.5, 0, -0.5, 0.5, 1, 0.5) : new AABB(minX, minY, minZ, maxX, maxY, maxZ);
		for (Map.Entry<Long, List<Integer>> row : rows.entrySet()) {
			int y = (int) (row.getKey() >> 32);
			int z = (int) (long) row.getKey();
			List<Integer> xs = row.getValue();
			xs.sort(null);
			int start = xs.get(0), prev = start;
			for (int i = 1; i <= xs.size(); i++) {
				int x = i < xs.size() ? xs.get(i) : Integer.MIN_VALUE;
				if (x == prev || x == prev + 1) {
					prev = Math.max(prev, x);
					continue;
				}
				float half = (prev - start + 1) / 2f;
				Box3D.bodyAddBox(body, half - SKIN, 0.5f, 0.5f - SKIN, (start + prev) / 2f, y + 0.5f, z, 1f, FRICTION, RESTITUTION, false);
				start = prev = x;
			}
		}
		Box3D.bodyUpdateMass(body);
		LIVE.incrementAndGet();
		lastPos = s.pos;
		lastRot.set(s.rot);
	}

	/** One tick in place of {@link ShipPhysics#step}'s own moving (pull and drag already set in {@code s}). */
	/** Self-tests: what the last step did. */
	public static final boolean DEBUG = System.getProperty("minehouse.selftest") != null;
	public String debug = "";

	/** Faster than this (blocks/tick, 5 m/s in Outer Wilds) it is not landed, touching or not. */
	static final double LANDED_SPEED = 0.25;
	/** Whether the last step found it landed on its belly. */
	public boolean landed;

	public void step(ShipPhysics.State s, ShipPhysics.Controls c, boolean piloted, double power, Terrain terrain) {
		ticks++;
		if (!s.pos.equals(lastPos) || !s.rot.equals(lastRot, 1.0e-6f) || !s.velocity.equals(lastVelocity) || !s.spin.equals(lastSpin, 1.0e-6f)) {
			// Moved by something else: Box3D starts again from there, with its speed.
			Box3D.bodySetTransform(body, s.pos.x, s.pos.y, s.pos.z, s.rot.x, s.rot.y, s.rot.z, s.rot.w);
			Vector3f w = worldSpin(s, s.spin);
			Box3D.bodySetVelocity(body, (float) s.velocity.x * TPS, (float) s.velocity.y * TPS, (float) s.velocity.z * TPS, w.x, w.y, w.z);
		}
		layGround(s, terrain);

		double[] b = new double[13];
		Box3D.bodyGet(body, b);
		Vec3 v = new Vec3(b[7], b[8], b[9]).scale(1 / TPS);
		Vector3f spin = shipSpin(s, new Vector3f((float) b[10], (float) b[11], (float) b[12]));
		float mass = Math.max(Box3D.bodyMass(body), 1e-3f);
		// Landed, as Outer Wilds has it: standing on its own belly (the ground pushes along the ship's up, however the
		// ship is turned) and hardly moving. Upside down or on its side it is not: every thruster and turn works, and
		// thrust down (then pointing at the sky) or sideways takes it off (Timur 01.12: «когда я перевёрнут, я не могу
		// взлететь»).
		Vector3f belly = s.dir(0, 1, 0);
		boolean grounded = s.gravity > 0 && v.length() < LANDED_SPEED && Box3D.bodyTouching(body, belly.x, belly.y, belly.z, 0.7f) > 0;
		landed = grounded;
		// Ignition, as Outer Wilds: landed, thrust up does nothing for the first second it is held, then lifts.
		boolean lit = ShipPhysics.ignite(s, c, piloted);
		if (!piloted || grounded && (!c.up() || !lit)) {
			// On the ground it goes nowhere until thrust up lifts it off; with nobody at the helm nothing pushes it.
			// Box3D still lets it settle, slide off a slope and tip over.
			c = ShipPhysics.Controls.NONE;
		} else if (grounded) {
			// Lifting off: along its own up only, no sliding or turning while it stands on its belly.
			c = ShipPhysics.Controls.LIFT;
		}

		// Turning: the mouse's turn, with weight, from how the ship turns now (a bump turns it too).
		if (piloted && !grounded) {
			float maxSpin = ShipPhysics.maxSpin(power), follow = ShipPhysics.spinFollow(power);
			spin.x += (Mth.clamp(c.turnYaw(), -maxSpin, maxSpin) - spin.x) * follow;
			spin.y += (Mth.clamp(c.turnPitch(), -maxSpin, maxSpin) - spin.y) * follow;
			spin.z += (Mth.clamp(c.turnRoll(), -maxSpin, maxSpin) - spin.z) * follow + ShipPhysics.autoRoll(s);
		}
		if (spin.lengthSquared() < 1.0e-4f) {
			spin.zero();
		}
		Vector3f w = worldSpin(s, spin);

		if (c.match()) {
			double brake = ShipPhysics.ACCEL * power * 1.5;
			v = v.length() <= brake ? Vec3.ZERO : v.subtract(v.normalize().scale(brake));
		}
		Box3D.bodySetVelocity(body, (float) v.x * TPS, (float) v.y * TPS, (float) v.z * TPS, w.x, w.y, w.z);

		// Engines and gravity, as forces (blocks/tick² to blocks/s²: × 400).
		Vector3f nose = s.dir(s.frontX, 0, s.frontZ);
		Vector3f right = s.dir(-s.frontZ, 0, s.frontX);
		Vector3f top = s.dir(0, 1, 0);
		float push = (c.forward() ? 1 : 0) - (c.back() ? 1 : 0);
		float slide = ((c.right() ? 1 : 0) - (c.left() ? 1 : 0)) * 0.7f;
		float lift = ((c.up() ? 1 : 0) - (c.down() ? 1 : 0)) * 0.8f;
		Vector3f thrust = nose.mul(push).add(right.mul(slide)).add(top.mul(lift)).mul((float) (ShipPhysics.ACCEL * power));
		float k = mass * TPS * TPS;
		Box3D.bodyApplyForce(body, (float) (thrust.x + s.down.x * s.gravity) * k, (float) (thrust.y + s.down.y * s.gravity) * k,
				(float) (thrust.z + s.down.z * s.gravity) * k);
		// Drag per tick as Box3D's damping per sub-step: (1 / (1 + h c))^n = drag.
		double drag = piloted ? s.drag : s.gravity == 0 ? s.drag : 0.8;
		float h = 1f / TPS / SUB_STEPS;
		float linear = drag >= 1 ? 0 : (float) ((Math.pow(drag, -1.0 / SUB_STEPS) - 1) / h);
		Box3D.bodySetDamping(body, linear, piloted ? 0 : 2f);

		Box3D.worldStep(world, 1f / TPS, SUB_STEPS);
		if (DEBUG) {
			double[] d = new double[13];
			Box3D.bodyGet(body, d);
			debug = String.format(java.util.Locale.ROOT, "grounded %s up %s mass %.1f v before %.3f %.3f %.3f after %.3f %.3f %.3f lift %.3f grav %.3f y %.3f",
					grounded, c.up(), mass, v.x, v.y, v.z, d[7] / TPS, d[8] / TPS, d[9] / TPS, lift * ShipPhysics.ACCEL * power, s.gravity, d[1]);
		}

		Box3D.bodyGet(body, b);
		Vec3 after = new Vec3(b[7], b[8], b[9]).scale(1 / TPS);
		double max = ShipPhysics.maxSpeed(power);
		if (after.length() > max) {
			after = after.normalize().scale(max);
			Box3D.bodySetVelocity(body, (float) after.x * TPS, (float) after.y * TPS, (float) after.z * TPS, (float) b[10], (float) b[11],
					(float) b[12]);
		}
		s.pos = new Vec3(b[0], b[1], b[2]);
		s.turnTo(new Quaternionf((float) b[3], (float) b[4], (float) b[5], (float) b[6]));
		s.velocity = after.lengthSqr() < 1.0e-8 ? Vec3.ZERO : after;
		s.spin.set(shipSpin(s, new Vector3f((float) b[10], (float) b[11], (float) b[12])));
		if (s.spin.lengthSquared() < 1.0e-4f) {
			s.spin.zero();
		}
		lastPos = s.pos;
		lastRot.set(s.rot);
		lastVelocity = s.velocity;
		lastSpin.set(s.spin);
	}

	/**
	 * The ship's turning as {@link ShipPhysics.State#spin} has it (degrees a tick about its top, side and front,
	 * as {@link ShipPhysics#turned} turns) from Box3D's (radians a second, world).
	 */
	private static Vector3f shipSpin(ShipPhysics.State s, Vector3f worldOmega) {
		Vector3f l = s.rot.transformInverse(worldOmega, new Vector3f()).mul(Mth.RAD_TO_DEG / TPS);
		float yaw = -l.y;
		float pitch = l.x * s.frontZ - l.z * s.frontX;
		float roll = l.x * s.frontX + l.z * s.frontZ;
		return new Vector3f(yaw, pitch, roll);
	}

	/** Back from {@link #shipSpin}. */
	private static Vector3f worldSpin(ShipPhysics.State s, Vector3f spin) {
		Vector3f l = new Vector3f(spin.y * s.frontZ + spin.z * s.frontX, -spin.x, -spin.y * s.frontX + spin.z * s.frontZ);
		return s.rot.transform(l).mul(Mth.DEG_TO_RAD * TPS);
	}

	/** Gives Box3D the world's blocks around where the ship is and goes this tick, a 16³ section at a time. */
	private void layGround(ShipPhysics.State s, Terrain terrain) {
		String key = terrain.world();
		if (ground == 0 || !key.equals(groundWorld) || Math.abs(s.pos.x - ax) > REANCHOR || Math.abs(s.pos.y - ay) > REANCHOR
				|| Math.abs(s.pos.z - az) > REANCHOR) {
			if (ground != 0) {
				Box3D.bodyDestroy(ground);
			}
			sections.clear();
			ax = Math.floor(s.pos.x);
			ay = Math.floor(s.pos.y);
			az = Math.floor(s.pos.z);
			groundWorld = key;
			ground = Box3D.bodyCreate(world, 0, ax, ay, az, 0, 0, 0, 1);
		}
		AABB box = worldBox(s).expandTowards(s.velocity.scale(2)).inflate(MARGIN);
		int sx0 = SectionPos.blockToSectionCoord(Mth.floor(box.minX)), sx1 = SectionPos.blockToSectionCoord(Mth.floor(box.maxX));
		int sy0 = SectionPos.blockToSectionCoord(Mth.floor(box.minY)), sy1 = SectionPos.blockToSectionCoord(Mth.floor(box.maxY));
		int sz0 = SectionPos.blockToSectionCoord(Mth.floor(box.minZ)), sz1 = SectionPos.blockToSectionCoord(Mth.floor(box.maxZ));
		java.util.Set<Long> want = new java.util.HashSet<>();
		Map<Long, Long> changed = CHANGED.getOrDefault(key, Map.of());
		for (int sx = sx0; sx <= sx1; sx++) {
			for (int sy = sy0; sy <= sy1; sy++) {
				for (int sz = sz0; sz <= sz1; sz++) {
					long id = SectionPos.asLong(sx, sy, sz);
					want.add(id);
					Section sec = sections.get(id);
					if (sec != null && changed.getOrDefault(id, 0L) <= sec.stamp && !(sec.unloaded && ticks - sec.built >= RETRY)) {
						continue;
					}
					if (sec != null) {
						drop(sec);
					} else {
						sec = new Section();
						sections.put(id, sec);
					}
					build(sec, sx, sy, sz, terrain);
				}
			}
		}
		for (Iterator<Map.Entry<Long, Section>> it = sections.entrySet().iterator(); it.hasNext();) {
			Map.Entry<Long, Section> e = it.next();
			if (!want.contains(e.getKey())) {
				drop(e.getValue());
				it.remove();
			}
		}
	}

	/** The ship's box in the world, turned. */
	private AABB worldBox(ShipPhysics.State s) {
		double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, minZ = Double.MAX_VALUE;
		double maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE, maxZ = -Double.MAX_VALUE;
		Vector3f v = new Vector3f();
		for (int i = 0; i < 8; i++) {
			s.rot.transform((float) ((i & 1) == 0 ? local.minX : local.maxX), (float) ((i & 2) == 0 ? local.minY : local.maxY),
					(float) ((i & 4) == 0 ? local.minZ : local.maxZ), v);
			minX = Math.min(minX, v.x);
			minY = Math.min(minY, v.y);
			minZ = Math.min(minZ, v.z);
			maxX = Math.max(maxX, v.x);
			maxY = Math.max(maxY, v.y);
			maxZ = Math.max(maxZ, v.z);
		}
		return new AABB(minX, minY, minZ, maxX, maxY, maxZ).move(s.pos);
	}

	private void drop(Section sec) {
		for (long shape : sec.shapes) {
			Box3D.shapeDestroy(shape, false);
		}
		sec.shapes.clear();
	}

	/**
	 * One section's blocks as boxes: whole blocks in columns, one box a run, and only runs with a side in the open
	 * (the inside of the ground never touches the ship); other shapes as their own boxes; a section not loaded as
	 * one solid box.
	 */
	private void build(Section sec, int sx, int sy, int sz, Terrain terrain) {
		sec.built = ticks;
		sec.stamp = CLOCK.get();
		sec.unloaded = false;
		int x0 = SectionPos.sectionToBlockCoord(sx), y0 = SectionPos.sectionToBlockCoord(sy), z0 = SectionPos.sectionToBlockCoord(sz);
		// 0 open, 1 whole block, 2 other shape; boxes of the "other" ones kept aside.
		byte[] kind = new byte[18 * 18 * 18];
		List<AABB> tmp = new ArrayList<>();
		Map<Integer, List<AABB>> partial = new HashMap<>();
		for (int dx = -1; dx <= 16; dx++) {
			for (int dy = -1; dy <= 16; dy++) {
				for (int dz = -1; dz <= 16; dz++) {
					tmp.clear();
					boolean inside = dx >= 0 && dx < 16 && dy >= 0 && dy < 16 && dz >= 0 && dz < 16;
					if (!terrain.boxes(x0 + dx, y0 + dy, z0 + dz, tmp)) {
						if (inside && dx == 0 && dy == 0 && dz == 0) {
							// Not loaded: the whole section is a wall (until it is).
							sec.unloaded = true;
							sec.shapes.add(Box3D.bodyAddBox(ground, 8, 8, 8, (float) (x0 + 8 - ax), (float) (y0 + 8 - ay), (float) (z0 + 8 - az), 0,
									FRICTION, RESTITUTION, false));
							return;
						}
						kind[idx(dx, dy, dz)] = 1;
						continue;
					}
					if (tmp.isEmpty()) {
						continue;
					}
					boolean whole = tmp.size() == 1 && tmp.get(0).getXsize() >= 0.999 && tmp.get(0).getYsize() >= 0.999 && tmp.get(0).getZsize() >= 0.999;
					kind[idx(dx, dy, dz)] = (byte) (whole ? 1 : 2);
					if (!whole && inside) {
						partial.put(idx(dx, dy, dz), new ArrayList<>(tmp));
					}
				}
			}
		}
		for (int dx = 0; dx < 16; dx++) {
			for (int dz = 0; dz < 16; dz++) {
				int dy = 0;
				while (dy < 16) {
					if (kind[idx(dx, dy, dz)] != 1) {
						dy++;
						continue;
					}
					int start = dy;
					boolean open = false;
					while (dy < 16 && kind[idx(dx, dy, dz)] == 1) {
						open |= kind[idx(dx - 1, dy, dz)] != 1 || kind[idx(dx + 1, dy, dz)] != 1 || kind[idx(dx, dy, dz - 1)] != 1
								|| kind[idx(dx, dy, dz + 1)] != 1 || kind[idx(dx, dy - 1, dz)] != 1 || kind[idx(dx, dy + 1, dz)] != 1;
						dy++;
					}
					if (open) {
						float half = (dy - start) / 2f;
						sec.shapes.add(Box3D.bodyAddBox(ground, 0.5f, half, 0.5f, (float) (x0 + dx + 0.5 - ax), (float) (y0 + start + half - ay),
								(float) (z0 + dz + 0.5 - az), 0, FRICTION, RESTITUTION, false));
					}
				}
			}
		}
		for (Map.Entry<Integer, List<AABB>> e : partial.entrySet()) {
			int i = e.getKey();
			int dx = i / (18 * 18) - 1, dy = i / 18 % 18 - 1, dz = i % 18 - 1;
			for (AABB a : e.getValue()) {
				float hx = (float) Math.max(a.getXsize() / 2, 0.01), hy = (float) Math.max(a.getYsize() / 2, 0.01),
						hz = (float) Math.max(a.getZsize() / 2, 0.01);
				Vec3 m = a.getCenter();
				sec.shapes.add(Box3D.bodyAddBox(ground, hx, hy, hz, (float) (x0 + dx + m.x - ax), (float) (y0 + dy + m.y - ay),
						(float) (z0 + dz + m.z - az), 0, FRICTION, RESTITUTION, false));
			}
		}
	}

	private static int idx(int dx, int dy, int dz) {
		return ((dx + 1) * 18 + dy + 1) * 18 + dz + 1;
	}

	@Override
	public void close() {
		if (!closed) {
			closed = true;
			Box3D.worldDestroy(world);
			if (LIVE.decrementAndGet() == 0) {
				CHANGED.clear();
			}
		}
	}
}
