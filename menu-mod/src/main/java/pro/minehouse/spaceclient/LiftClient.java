package pro.minehouse.spaceclient;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;

/**
 * Gravity lifts of the Space mod, moved on this client so they carry you without lag: the server
 * says where they are, which way they point, how long and how fast ({@link ShipPayloads.Lifts},
 * once a second) and leaves the push to us ({@link LiftPhysics}, the same as the server's).
 * Right click on a lift with an empty hand opens its speed slider ({@link LiftScreen}).
 */
public final class LiftClient {
	private static long[] pos = new long[0];
	private static int[] lengths = new int[0];
	private static int[] dirs = new int[0];
	private static float[] speeds = new float[0];

	private LiftClient() {
	}

	static void register() {
		UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
			if (!level.isClientSide() || hand != InteractionHand.MAIN_HAND || !player.getMainHandItem().isEmpty() || player.isShiftKeyDown()) {
				return InteractionResult.PASS;
			}
			int i = indexOf(hit.getBlockPos());
			if (i < 0) {
				return InteractionResult.PASS;
			}
			Minecraft.getInstance().gui.setScreen(new LiftScreen(hit.getBlockPos(), speeds[i]));
			return InteractionResult.SUCCESS;
		});
	}

	static int indexOf(BlockPos at) {
		long key = at.asLong();
		for (int i = 0; i < pos.length; i++) {
			if (pos[i] == key) {
				return i;
			}
		}
		return -1;
	}

	/** From the slider: tell the server, and push with the new speed at once. */
	static void setSpeed(BlockPos at, float speed) {
		int i = indexOf(at);
		if (i >= 0) {
			speeds[i] = speed;
		}
		ClientPlayNetworking.send(new ShipPayloads.LiftSpeed(at.getX(), at.getY(), at.getZ(), speed));
	}

	static void receive(ShipPayloads.Lifts lifts) {
		pos = lifts.pos();
		lengths = lifts.lengths();
		dirs = lifts.dirs();
		float[] s = new float[lifts.speeds().length];
		for (int i = 0; i < s.length; i++) {
			s[i] = lifts.speeds()[i] / 100f;
		}
		speeds = s;
	}

	static void clear() {
		pos = new long[0];
		lengths = new int[0];
		dirs = new int[0];
		speeds = new float[0];
	}

	/** At the start of a tick, before the player moves. */
	static void tick(Minecraft mc) {
		LocalPlayer player = mc.player;
		if (player == null || pos.length == 0 || player.isPassenger() || player.isSpectator() || player.getAbilities().flying) {
			return;
		}
		Vec3 middle = player.position().add(0, player.getBbHeight() / 2, 0);
		for (int i = 0; i < pos.length && i < lengths.length && i < dirs.length && i < speeds.length; i++) {
			BlockPos base = BlockPos.of(pos[i]);
			Direction dir = Direction.from3DDataValue(dirs[i]);
			if (!LiftPhysics.inColumn(middle, base, dir, lengths[i])) {
				continue;
			}
			Vec2 mv = player.input.getMoveVector();
			Vec3 walk = LiftPhysics.walk(mv.y, mv.x, player.getYRot());
			player.setDeltaMovement(LiftPhysics.push(middle, player.getDeltaMovement(), base, dir, lengths[i], speeds[i], player.isShiftKeyDown(), walk));
			player.resetFallDistance();
			return;
		}
	}
}
