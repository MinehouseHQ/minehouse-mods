package pro.minehouse.spaceclient;

import org.joml.Quaternionf;
import org.joml.Vector3f;

import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * How a player on a planet's side is seen: the camera turned into their face's frame (turning over an
 * edge smoothly, not in one frame) and everyone's model standing along their face.
 */
public final class WalkView {
	/** The camera's own face turn, easing toward the player's face. */
	private static final Quaternionf CAMERA = new Quaternionf();
	private static long lastNanos;

	private WalkView() {
	}

	/** The camera player's face turn this frame, eased: about a quarter of a second to swing over an edge. */
	public static Quaternionf camera(Entity e) {
		int f = Walk.face(e);
		Quaternionf target = Walk.rotation(f);
		long now = System.nanoTime();
		float dt = lastNanos == 0 ? 1f : Math.min(1f, (now - lastNanos) / 1.0e9f);
		lastNanos = now;
		float k = 1f - (float) Math.exp(-dt * 12f);
		if (CAMERA.dot(target) < 0) {
			target.mul(-1);
		}
		CAMERA.slerp(target, k);
		if (CAMERA.dot(target) > 0.99999f) {
			CAMERA.set(target);
		}
		return new Quaternionf(CAMERA);
	}

	/** Whether the camera is turned at all (on a side, or still swinging back). */
	public static boolean cameraTurned(Entity e) {
		return Walk.face(e) > 0 || Math.abs(CAMERA.w) < 0.99999f;
	}

	/** Eyes of the camera player along the eased up. */
	public static Vec3 eye(Entity e, float partial, double eyeHeight, Quaternionf turn) {
		Vector3f up = turn.transform(new Vector3f(0, 1, 0));
		double x = Mth.lerp(partial, e.xo, e.getX()), y = Mth.lerp(partial, e.yo, e.getY()), z = Mth.lerp(partial, e.zo, e.getZ());
		return new Vec3(x + up.x * eyeHeight, y + up.y * eyeHeight, z + up.z * eyeHeight);
	}

	/** How a player's model is turned: along their face (the camera player's eased, as the camera is). */
	public static Quaternionf model(Entity e) {
		if (Walk.face(e) <= 0 && !(e == Minecraft.getInstance().player && Math.abs(CAMERA.w) < 0.99999f)) {
			return null;
		}
		if (e == Minecraft.getInstance().player) {
			return new Quaternionf(CAMERA);
		}
		return Walk.rotation(Walk.face(e));
	}
}
