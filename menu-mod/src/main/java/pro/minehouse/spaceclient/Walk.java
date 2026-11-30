package pro.minehouse.spaceclient;

import java.util.List;

import org.joml.Quaternionf;
import org.joml.Vector3f;

import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Players on foot in space (Timur 30.11, step 2 of one scene): near a cube planet, down is into its nearest
 * face, so you walk on any side of it, and walking off an edge you fall onto the next side; far from
 * planets you float. The same on the server and on clients with the mod: must stay the same as
 * pro.minehouse.space.Walk in the Space mod (mods/space-mod).
 *
 * <p>Every player has a face: {@link #VANILLA} outside space, 0-5 a planet's face ({@link ShipPhysics.Cube}),
 * {@link #FLOAT} out in space. On a face the player lives in that face's frame: their yaw and pitch, the
 * way they walk, jump and fall are the vanilla ones turned by {@link #rotation}; their box lies along it,
 * their eyes are over their feet along the face's up. Down is a function of where you are (with a little
 * hysteresis at the edges), so the server and every client agree without telling each other.
 */
public final class Walk {
	public static final int VANILLA = -1;
	public static final int FLOAT = 6;
	/** How much further over the next face you must be before down turns to it (no flicking on an edge). */
	private static final double EDGE = 1.0;
	/** Drag floating in space, a tick. */
	private static final double FLOAT_DRAG = 0.96;
	private static final float FLOAT_PUSH = 0.03f;

	private static final Quaternionf[] ROT = new Quaternionf[7];

	static {
		for (int f = 0; f < 6; f++) {
			ROT[f] = ShipPhysics.Cube.toCube(f);
		}
		ROT[FLOAT] = new Quaternionf();
	}

	private Walk() {
	}

	public static boolean isSpace(Level level) {
		return level != null && "minehouse-space:space".equals(level.dimension().identifier().toString());
	}

	/** The face of a player or a mob (VANILLA for anything else). */
	public static int face(Entity e) {
		if (!(e instanceof LivingEntity)) {
			return VANILLA;
		}
		return ((Faced) e).minehouseSpace$face() - 1;
	}

	/** On a face that is not plain vanilla walking: a side, the bottom, or floating. */
	public static boolean turned(Entity e) {
		int f = face(e);
		return f > 0;
	}

	/** Turns the face's frame (x, up, z) into the world's; a copy. */
	public static Quaternionf rotation(int f) {
		return new Quaternionf(f < 0 ? ROT[0] : ROT[f]);
	}

	/** Where the face's up points in the world. */
	public static Vec3 up(int f) {
		Vector3f u = rotation(f).transform(new Vector3f(0, 1, 0));
		return new Vec3(u.x, u.y, u.z);
	}

	public static Vec3 toWorld(int f, Vec3 local) {
		Vector3f v = rotation(f).transform(new Vector3f((float) local.x, (float) local.y, (float) local.z));
		return new Vec3(v.x, v.y, v.z);
	}

	public static Vec3 toLocal(int f, Vec3 world) {
		Vector3f v = rotation(f).conjugate().transform(new Vector3f((float) world.x, (float) world.y, (float) world.z));
		return new Vec3(v.x, v.y, v.z);
	}

	/** Which face down is at {@code p} for someone who was on {@code was}. */
	public static int faceAt(Level level, Vec3 p, int was) {
		if (!isSpace(level)) {
			return VANILLA;
		}
		ShipPhysics.Planets.Body b = ShipPhysics.Planets.near(p);
		if (b == null) {
			return FLOAT;
		}
		double[] rel = { p.x - b.x(), p.y - b.y(), p.z - b.z() };
		int f = ShipPhysics.Cube.faceOut(rel[0], rel[1], rel[2]);
		if (was >= 0 && was < 6 && was != f && Math.abs(rel[axis(f)]) - Math.abs(rel[axis(was)]) < EDGE) {
			return was;
		}
		return f;
	}

	private static int axis(int f) {
		return switch (f) {
			case 1, 3 -> 0;
			case 0, 5 -> 1;
			default -> 2;
		};
	}

	/**
	 * Once a tick for every player and mob, before they move: works out their face; if it changed, lays their
	 * box along it and (for whoever this side moves) keeps them looking the same way in the world.
	 */
	public static void update(LivingEntity p) {
		int was = face(p);
		int now = faceAt(p.level(), p.position(), was);
		if (now == was) {
			return;
		}
		((Faced) p).minehouseSpace$setFace(now + 1);
		if (p.isLocalInstanceAuthoritative() && was != VANILLA && now != VANILLA) {
			// Turn the view over the edge with the ground (the shortest turn from the old up to the new), so
			// what was ahead along the old face is ahead along the new one.
			Vector3f from = rotation(was).transform(new Vector3f(0, 1, 0)), to = rotation(now).transform(new Vector3f(0, 1, 0));
			Vec3 seen = toWorld(was, Entity.calculateViewVector(p.getXRot(), p.getYRot()));
			Vector3f turned = new Quaternionf().rotationTo(from, to).transform(new Vector3f((float) seen.x, (float) seen.y, (float) seen.z));
			Vec3 look = toLocal(now, new Vec3(turned.x, turned.y, turned.z));
			float yaw = (float) Math.toDegrees(Math.atan2(-look.x, look.z));
			float pitch = (float) -Math.toDegrees(Math.asin(Mth.clamp(look.y, -1, 1)));
			p.setYRot(yaw);
			p.setXRot(pitch);
			p.yRotO = yaw;
			p.xRotO = pitch;
			p.setYHeadRot(yaw);
			p.setYBodyRot(yaw);
		}
		p.setPos(p.position());
	}

	/** The box of something {@code dims} big standing at {@code pos} on face f. */
	public static AABB box(int f, EntityDimensions dims, Vec3 pos) {
		double w = dims.width() / 2.0, h = dims.height();
		Vec3 a = toWorld(f, new Vec3(-w, 0, -w)), b = toWorld(f, new Vec3(w, h, w));
		return new AABB(pos.x + a.x, pos.y + a.y, pos.z + a.z, pos.x + b.x, pos.y + b.y, pos.z + b.z);
	}

	/** Eyes over the feet along the face's up. */
	public static Vec3 eye(int f, Vec3 feet, double eyeHeight) {
		return feet.add(up(f).scale(eyeHeight));
	}

	/**
	 * One tick of walking (or floating) in the face's frame: vanilla's walking in the air and on the ground,
	 * turned. Collisions are worked out here (with stepping up along the face), so vanilla's move gets a
	 * movement that already fits.
	 */
	public static void travel(LivingEntity e, Vec3 input, int f) {
		Vec3 dm = toLocal(f, e.getDeltaMovement());
		if (f == FLOAT) {
			Vec3 push = inputVector(input, FLOAT_PUSH, e.getYRot());
			double up = e instanceof Player p && p.isShiftKeyDown() ? -FLOAT_PUSH : jumping(e) ? FLOAT_PUSH : 0;
			Vec3 want = dm.add(push).add(0, up, 0);
			Vec3 moved = fit(e, want, f, false);
			e.move(MoverType.SELF, moved);
			e.setDeltaMovement(moved.scale(FLOAT_DRAG));
			e.resetFallDistance();
			return;
		}
		boolean ground = e.onGround();
		BlockPos under = BlockPos.containing(e.position().add(up(f).scale(-0.5)));
		float friction = ground ? e.level().getBlockState(under).getBlock().getFriction() : 1.0f;
		float speed = ground ? e.getSpeed() * (0.21600002f / (friction * friction * friction)) : e.isSprinting() ? 0.025999999f : 0.02f;
		dm = dm.add(inputVector(input, speed, e.getYRot()));
		Vec3 want = toWorld(f, dm);
		Vec3 moved = fit(e, want, f, ground);
		Vec3 from = e.position();
		e.move(MoverType.SELF, moved);
		Vec3 did = toLocal(f, e.position().subtract(from));
		boolean landed = dm.y < 0 && did.y > dm.y + 1.0e-6;
		double x = Math.abs(did.x - dm.x) > 1.0e-6 ? 0 : dm.x;
		double y = Math.abs(did.y - dm.y) > 1.0e-6 ? 0 : dm.y;
		double z = Math.abs(did.z - dm.z) > 1.0e-6 ? 0 : dm.z;
		e.setOnGround(landed);
		e.horizontalCollision = x != dm.x || z != dm.z;
		y -= e.getGravity();
		float drag = friction * 0.91f;
		e.setDeltaMovement(toWorld(f, new Vec3(x * drag, y * 0.98, z * drag)));
		e.resetFallDistance();
	}

	/** The flying player's last movement, as {@link #fly} left it (vanilla adds its own up and down in the world's y before travel). */
	private static final java.util.Map<Player, Vec3> FLOWN = new java.util.WeakHashMap<>();

	/**
	 * Creative flight on a face (Timur 30.11: «полет в креативе по планете криво работает»): vanilla's, in the
	 * face's frame. Jump and sneak go along the face's up, the drag is vanilla's (0.91 across, 0.6 up and down),
	 * and landing on the face ends the flight as on the ground at home.
	 */
	public static void fly(Player p, Vec3 input, int f) {
		Vec3 last = FLOWN.get(p);
		Vec3 dm = toLocal(f, last != null ? last : p.getDeltaMovement());
		float speed = p.getAbilities().getFlyingSpeed() * (p.isSprinting() ? 2 : 1);
		int up = (jumping(p) ? 1 : 0) - (p.isShiftKeyDown() ? 1 : 0);
		dm = dm.add(inputVector(input, speed, p.getYRot())).add(0, up * p.getAbilities().getFlyingSpeed() * 3.0, 0);
		Vec3 from = p.position();
		p.move(MoverType.SELF, fit(p, toWorld(f, dm), f, false));
		Vec3 did = toLocal(f, p.position().subtract(from));
		p.setOnGround(dm.y < 0 && did.y > dm.y + 1.0e-6);
		Vec3 next = new Vec3(did.x * 0.91, did.y * 0.6, did.z * 0.91);
		FLOWN.put(p, toWorld(f, next));
		p.setDeltaMovement(toWorld(f, next));
		p.resetFallDistance();
	}

	/** What a mob on a side is doing ({@link #wander}): walking yaw (NaN standing) and ticks left. */
	private static final java.util.Map<Mob, float[]> WANDER = new java.util.WeakHashMap<>();

	/**
	 * A mob's mind on a planet's side (Timur 30.11: «мобы боком стоят ... а должны поворачиваться»): vanilla's
	 * goals and paths think in the world's up, so on a side they would walk into the air. Here it idles and
	 * strolls about in the face's frame instead (turning, walking a few seconds, jumping onto a block in the
	 * way), a little faster when hurt. On the top face vanilla's own mind runs as at home.
	 */
	public static void wander(Mob m, int f) {
		m.getNavigation().stop();
		float[] w = WANDER.computeIfAbsent(m, k -> new float[] { Float.NaN, 0 });
		var r = m.getRandom();
		boolean scared = m.hurtTime > 0;
		if (scared && Float.isNaN(w[0])) {
			w[1] = 0;
		}
		if (--w[1] <= 0) {
			if (scared || r.nextInt(3) == 0) {
				w[0] = r.nextFloat() * 360f - 180f;
				w[1] = scared ? 30 + r.nextInt(30) : 40 + r.nextInt(60);
			} else {
				w[0] = Float.NaN;
				w[1] = 60 + r.nextInt(120);
			}
		}
		m.setXxa(0);
		m.setYya(0);
		if (f == FLOAT || Float.isNaN(w[0])) {
			m.setSpeed(0);
			m.setJumping(false);
			return;
		}
		// Ease round to the way it is going, as vanilla's body control does.
		float yaw = Mth.approachDegrees(m.getYRot(), w[0], 12f);
		m.setYRot(yaw);
		m.setYHeadRot(yaw);
		m.setSpeed((float) m.getAttributeValue(Attributes.MOVEMENT_SPEED) * (scared ? 1.25f : 1f));
		m.setJumping(m.horizontalCollision && m.onGround());
	}

	/** Forgets the flight once the player stops flying or leaves the faces. */
	public static void landed(Player p) {
		FLOWN.remove(p);
	}

	/** A jump off the face: vanilla's, along its up. */
	public static void jump(LivingEntity e, int f, float power) {
		Vec3 dm = toLocal(f, e.getDeltaMovement());
		dm = new Vec3(dm.x, Math.max(power, dm.y), dm.z);
		if (e.isSprinting()) {
			float a = e.getYRot() * Mth.DEG_TO_RAD;
			dm = dm.add(-Mth.sin(a) * 0.2, 0, Mth.cos(a) * 0.2);
		}
		e.setDeltaMovement(toWorld(f, dm));
		e.needsSync = true;
	}

	private static boolean jumping(LivingEntity e) {
		return ((LivingEntityJumping) e).minehouseSpace$jumping();
	}

	/** Vanilla's input vector: along the yaw in the face's frame. */
	private static Vec3 inputVector(Vec3 input, float speed, float yRot) {
		double len = input.lengthSqr();
		if (len < 1.0e-7) {
			return Vec3.ZERO;
		}
		Vec3 m = (len > 1.0 ? input.normalize() : input).scale(speed);
		float sin = Mth.sin(yRot * Mth.DEG_TO_RAD), cos = Mth.cos(yRot * Mth.DEG_TO_RAD);
		return new Vec3(m.x * cos - m.z * sin, m.y, m.z * cos + m.x * sin);
	}

	/** How much of {@code want} (world) fits, stepping up along the face onto a block in the way when on the ground. */
	private static Vec3 fit(LivingEntity e, Vec3 want, int f, boolean ground) {
		AABB box = e.getBoundingBox();
		Level level = e.level();
		Vec3 got = Entity.collideBoundingBox(e, want, box, level, List.of());
		float step = (float) e.getAttributeValue(Attributes.STEP_HEIGHT);
		if (!ground || step <= 0 || f == FLOAT) {
			return got;
		}
		Vec3 lw = toLocal(f, want), lg = toLocal(f, got);
		if (Math.abs(lg.x - lw.x) < 1.0e-7 && Math.abs(lg.z - lw.z) < 1.0e-7) {
			return got;
		}
		Vec3 up = Entity.collideBoundingBox(e, toWorld(f, new Vec3(0, step, 0)), box, level, List.of());
		AABB b1 = box.move(up);
		Vec3 across = Entity.collideBoundingBox(e, toWorld(f, new Vec3(lw.x, 0, lw.z)), b1, level, List.of());
		AABB b2 = b1.move(across);
		double rose = toLocal(f, up).y;
		Vec3 down = Entity.collideBoundingBox(e, toWorld(f, new Vec3(0, -rose + Math.min(lw.y, 0), 0)), b2, level, List.of());
		Vec3 stepped = up.add(across).add(down);
		Vec3 ls = toLocal(f, stepped);
		return ls.x * ls.x + ls.z * ls.z > lg.x * lg.x + lg.z * lg.z + 1.0e-7 ? stepped : got;
	}

	/** Where an entity keeps its face, plus one (so a new one's 0 is {@link #VANILLA}). */
	public interface Faced {
		int minehouseSpace$face();

		void minehouseSpace$setFace(int facePlusOne);
	}

	/** Lets {@link Walk} see whether a living entity is holding jump. */
	public interface LivingEntityJumping {
		boolean minehouseSpace$jumping();
	}
}
