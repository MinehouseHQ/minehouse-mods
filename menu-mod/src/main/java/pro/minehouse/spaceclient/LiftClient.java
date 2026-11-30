package pro.minehouse.spaceclient;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/**
 * Gravity lifts of the Space mod, moved on this client so they carry you without lag: the server
 * says where they are ({@link ShipPayloads.Lifts}, once a second) and leaves the push to us. Must
 * push like pro.minehouse.space.GravityLift#push in the Space mod.
 */
public final class LiftClient {
	static final double RADIUS = 0.8;
	static final double UP = 0.5, DOWN = -0.25;

	private static long[] pos = new long[0];
	private static int[] tops = new int[0];

	private LiftClient() {
	}

	static void receive(ShipPayloads.Lifts lifts) {
		pos = lifts.pos();
		tops = lifts.tops();
	}

	static void clear() {
		pos = new long[0];
		tops = new int[0];
	}

	/** At the start of a tick, before the player moves. */
	static void tick(Minecraft mc) {
		LocalPlayer player = mc.player;
		if (player == null || pos.length == 0 || player.isPassenger() || player.isSpectator() || player.getAbilities().flying) {
			return;
		}
		Vec3 at = player.position();
		for (int i = 0; i < pos.length; i++) {
			BlockPos base = BlockPos.of(pos[i]);
			int top = tops[i];
			if (Math.abs(at.x - (base.getX() + 0.5)) < RADIUS && Math.abs(at.z - (base.getZ() + 0.5)) < RADIUS && at.y >= base.getY() + 0.5
					&& at.y < top) {
				player.setDeltaMovement(push(at, player.getDeltaMovement(), base, top, player.isShiftKeyDown()));
				player.resetFallDistance();
				return;
			}
		}
	}

	static Vec3 push(Vec3 at, Vec3 v, BlockPos base, int top, boolean sneaking) {
		double target;
		if (sneaking) {
			target = DOWN;
		} else if (at.y > top - 2.2) {
			target = (top - 2.2 - at.y) * 0.3;
		} else {
			target = Math.min(UP, v.y + 0.12);
		}
		double cx = base.getX() + 0.5, cz = base.getZ() + 0.5;
		double vx = v.x * 0.85 + (cx - at.x) * 0.06;
		double vz = v.z * 0.85 + (cz - at.z) * 0.06;
		return new Vec3(vx, target / 0.98 + 0.08, vz);
	}
}
