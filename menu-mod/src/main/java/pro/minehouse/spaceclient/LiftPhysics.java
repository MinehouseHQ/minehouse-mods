package pro.minehouse.spaceclient;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;

/**
 * How a gravity lift carries whoever is in its column, the same on the server and on clients with the
 * mod. Must stay the same as pro.minehouse.space.LiftPhysics in the Space mod (mods/space-mod).
 *
 * <p>A lift works along the way its top faces, set by the face it was placed on: up, down or to a
 * side. Its speed (Timur 30.11: set with a slider in its menu) runs from -1 to 1: above 0 it pushes
 * you away from itself and holds you near the far end, below 0 it pulls you in and holds you near
 * it, at 0 you just float. Sneaking goes the other way, gently. Across the column it draws you to
 * the middle, unless you walk, which takes you out of it. It cancels gravity, so a sideways lift is a
 * floating tube.
 */
public final class LiftPhysics {
	/** How long a column can be, in blocks. */
	public static final int LENGTH = 24;
	/** How far from the column's middle it still holds you. */
	public static final double RADIUS = 0.8;
	/** Blocks a tick at speed 1. */
	public static final double MAX_SPEED = 0.6;
	public static final double SNEAK = 0.25;
	/** Where it holds your middle: this far from the end of the column, or from the lift. */
	public static final double HOLD = 1.3;
	/** A new lift's speed. */
	public static final float DEFAULT_SPEED = 0.8f;

	private LiftPhysics() {
	}

	/** The column's axis goes through the lift block's middle. */
	public static Vec3 origin(BlockPos base) {
		return Vec3.atCenterOf(base);
	}

	/** How far along the column {@code middle} (an entity's middle) is, from the lift block's middle. */
	public static double along(Vec3 middle, BlockPos base, Direction dir) {
		Vec3 d = middle.subtract(origin(base));
		return d.x * dir.getStepX() + d.y * dir.getStepY() + d.z * dir.getStepZ();
	}

	private static Vec3 across(Vec3 v, Direction dir) {
		double a = v.x * dir.getStepX() + v.y * dir.getStepY() + v.z * dir.getStepZ();
		return v.subtract(a * dir.getStepX(), a * dir.getStepY(), a * dir.getStepZ());
	}

	/**
	 * Whether an entity's {@code middle} is in the column of the lift at {@code base} facing
	 * {@code dir}, {@code length} blocks to the first solid block.
	 */
	public static boolean inColumn(Vec3 middle, BlockPos base, Direction dir, int length) {
		double t = along(middle, base, dir);
		if (t < 0.5 || t > length - 0.5) {
			return false;
		}
		Vec3 r = across(middle.subtract(origin(base)), dir);
		return Math.abs(r.x) < RADIUS && Math.abs(r.y) < RADIUS && Math.abs(r.z) < RADIUS;
	}

	/**
	 * The velocity to give an entity whose middle is at {@code middle}, moving {@code v}, before it
	 * moves this tick; {@code walk} is the way its keys walk it (zero when they don't). Set before
	 * gravity (0.08) and drag (0.98) take their share of the vertical.
	 */
	public static Vec3 push(Vec3 middle, Vec3 v, BlockPos base, Direction dir, int length, float speed, boolean sneaking, Vec3 walk) {
		double t = along(middle, base, dir);
		double far = Math.max(1.0, length - 0.5 - HOLD);
		double near = Math.min(far, 0.5 + HOLD);
		double vAlong = v.x * dir.getStepX() + v.y * dir.getStepY() + v.z * dir.getStepZ();
		double max = Math.abs(speed) * MAX_SPEED;
		double target;
		if (sneaking) {
			target = speed < 0 ? SNEAK : -SNEAK;
		} else if (speed > 0) {
			target = t > far ? (far - t) * 0.3 : Math.min(max, vAlong + 0.12);
		} else if (speed < 0) {
			target = t < near ? (near - t) * 0.3 : Math.max(-max, vAlong - 0.12);
		} else {
			target = vAlong * 0.8;
		}
		// Across the column: walking takes you out; otherwise what is left of the velocity, eased, and a pull to the axis.
		Vec3 side = across(v, dir);
		Vec3 out = across(walk, dir);
		Vec3 a;
		if (out.lengthSqr() > 1.0e-4) {
			a = side.scale(0.95).add(out.normalize().scale(0.08));
		} else {
			a = side.scale(0.85).subtract(across(middle.subtract(origin(base)), dir).scale(0.06));
		}
		Vec3 want = a.add(target * dir.getStepX(), target * dir.getStepY(), target * dir.getStepZ());
		return new Vec3(want.x, want.y / 0.98 + 0.08, want.z);
	}

	/** The way a player's keys walk them: {@code forward} and {@code strafe} (left) of -1..1, turned by their yaw. */
	public static Vec3 walk(float forward, float strafe, float yaw) {
		if (forward == 0 && strafe == 0) {
			return Vec3.ZERO;
		}
		double r = Math.toRadians(yaw);
		double sin = Math.sin(r), cos = Math.cos(r);
		return new Vec3(-sin * forward + cos * strafe, 0, cos * forward + sin * strafe);
	}
}
