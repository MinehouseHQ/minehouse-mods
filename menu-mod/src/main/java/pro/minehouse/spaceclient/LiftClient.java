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
 * Right click on a lift with an empty hand opens its speed slider ({@link LiftScreen}). Its column is drawn
 * here as glowing rings that run the way it carries you, like the gravity lifts in Outer Wilds (Timur 30.11:
 * «надо убрать частицы и сделать чтобы шли кольца»); the server's particles are only for clients without the mod.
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

	/** Blocks between rings, and how fast they run at speed 1 (blocks a tick). */
	private static final double RING_GAP = 1.6, RING_RUN = 0.12;
	private static final float RING_IN = 0.52f, RING_OUT = 0.68f;
	private static final int RING_SEGMENTS = 40;
	/**
	 * The wave the rings ride (Timur 30.11: «как wave»): a swell runs up the column, rings in it grow wider and
	 * brighter, and each ring's edge ripples. Blocks from crest to crest, and how much a crest widens a ring.
	 */
	private static final double WAVE_LENGTH = 4.8, WAVE_SWELL = 0.45, RIPPLE = 0.07;

	/** Every frame: the rings of the lifts near the camera. */
	static void submit(net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext ctx) {
		Minecraft mc = Minecraft.getInstance();
		if (mc.level == null || pos.length == 0) {
			return;
		}
		Vec3 cam = mc.gameRenderer.mainCamera().position();
		// Ticks from the clock, not the world's: smooth every frame, whatever the ticks do (they went by in steps).
		double time = System.nanoTime() / 5.0e7;
		ctx.submitNodeCollector().submitCustomGeometry(ctx.poseStack(), net.minecraft.client.renderer.rendertype.RenderTypes.lightning(), (p, vc) -> {
			for (int i = 0; i < pos.length && i < lengths.length && i < dirs.length && i < speeds.length; i++) {
				BlockPos base = BlockPos.of(pos[i]);
				if (base.distToCenterSqr(cam) > 128 * 128 || speeds[i] == 0) {
					continue;
				}
				Direction dir = Direction.from3DDataValue(dirs[i]);
				Vec3 o = LiftPhysics.origin(base).subtract(cam);
				Vec3 d = new Vec3(dir.getStepX(), dir.getStepY(), dir.getStepZ());
				Vec3 u = dir.getAxis() == Direction.Axis.Y ? new Vec3(1, 0, 0) : new Vec3(0, 1, 0);
				Vec3 w = d.cross(u);
				double h = Math.max(1, lengths[i] - 0.5);
				// Pushing: pale violet rings rising; pulling: pink, running back down.
				int rgb = speeds[i] > 0 ? 0xB49CFF : 0xFF8CD2;
				double run = (time * RING_RUN * Math.abs(speeds[i])) % RING_GAP;
				for (double t = run; t < h; t += RING_GAP) {
					double along = 0.5 + (speeds[i] > 0 ? t : h - t);
					// Faint as it comes out of the block and as it nears the end of the column.
					double fade = Math.min(1, Math.min((along - 0.5) / 1.2, (h + 0.5 - along) / 1.5));
					if (fade <= 0) {
						continue;
					}
					// Where the swell is now: it runs the same way as the rings, a little faster, so they rise through it.
					double phase = 2 * Math.PI * (t / WAVE_LENGTH - time * RING_RUN * 1.6 * Math.abs(speeds[i]) / WAVE_LENGTH);
					double swell = 0.5 + 0.5 * Math.cos(phase);
					ring(p, vc, o.add(d.scale(along)), u, w, rgb, (int) (fade * (90 + 140 * swell)), 1 + WAVE_SWELL * swell, phase);
				}
			}
		});
	}

	private static void ring(com.mojang.blaze3d.vertex.PoseStack.Pose p, com.mojang.blaze3d.vertex.VertexConsumer vc, Vec3 c, Vec3 u, Vec3 w, int rgb, int alpha,
			double scale, double phase) {
		int argb = Math.min(255, alpha) << 24 | rgb;
		for (int k = 0; k < RING_SEGMENTS; k++) {
			double a0 = k * Math.PI * 2 / RING_SEGMENTS, a1 = (k + 1) * Math.PI * 2 / RING_SEGMENTS;
			// The edge ripples: four waves round it, turning with the swell.
			double s0 = scale * (1 + RIPPLE * Math.sin(4 * a0 + phase)), s1 = scale * (1 + RIPPLE * Math.sin(4 * a1 + phase));
			Vec3 r0 = u.scale(Math.cos(a0)).add(w.scale(Math.sin(a0))), r1 = u.scale(Math.cos(a1)).add(w.scale(Math.sin(a1)));
			Vec3 i0 = c.add(r0.scale(RING_IN * s0)), o0 = c.add(r0.scale(RING_OUT * s0)), o1 = c.add(r1.scale(RING_OUT * s1)), i1 = c.add(r1.scale(RING_IN * s1));
			// Both sides, so it shows from above and below.
			put(p, vc, i0, argb);
			put(p, vc, o0, argb);
			put(p, vc, o1, argb);
			put(p, vc, i1, argb);
			put(p, vc, i1, argb);
			put(p, vc, o1, argb);
			put(p, vc, o0, argb);
			put(p, vc, i0, argb);
		}
	}

	private static void put(com.mojang.blaze3d.vertex.PoseStack.Pose p, com.mojang.blaze3d.vertex.VertexConsumer vc, Vec3 v, int argb) {
		vc.addVertex(p, (float) v.x, (float) v.y, (float) v.z).setColor(argb);
	}
}
