package pro.minehouse.spaceclient;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Ship glue of the Space mod, drawn as line boxes (like Create's super glue) while you hold it: the
 * server sends the glued boxes near you and the corner you picked ({@link ShipPayloads.GlueBoxes},
 * every few ticks while you hold the glue). The box you look at turns red: a left click there takes
 * its glue off ({@link ShipPayloads.GlueRemove}) instead of breaking the block.
 */
public final class GlueClient {
	private static final int GLUED = 0xFF9CE65A, PICKING = 0xFFFFD54A, AIMED = 0xFFFF5A5A;
	/** Ticks the last boxes stay shown without a new packet (the server sends every 8 while you hold the glue). */
	private static final int FRESH = 20;

	private static int[] boxes = new int[0];
	private static BlockPos first;
	private static int age = Integer.MAX_VALUE / 2;
	private static int removeCooldown;

	private GlueClient() {
	}

	static void receive(ShipPayloads.GlueBoxes g) {
		boxes = g.boxes();
		first = g.picking() ? new BlockPos(g.x(), g.y(), g.z()) : null;
		age = 0;
		if (System.getProperty("minehouse.selftest") != null) {
			org.slf4j.LoggerFactory.getLogger("minehouse-space-client").info("Glue boxes: {} ints, picking {}", boxes.length, first);
		}
	}

	static void clear() {
		boxes = new int[0];
		first = null;
		age = Integer.MAX_VALUE / 2;
	}

	static void tick(Minecraft mc) {
		age++;
		if (removeCooldown > 0) {
			removeCooldown--;
		}
	}

	/** Holding the glue (the server still says so, and it looks like slime in a hand). */
	static boolean active() {
		Minecraft mc = Minecraft.getInstance();
		return age <= FRESH && mc.player != null
				&& (mc.player.getMainHandItem().is(Items.SLIME_BALL) || mc.player.getOffhandItem().is(Items.SLIME_BALL));
	}

	/** The box a click on {@code pos} takes the glue off: the smallest one holding it (the same as the server's Glue.removeAt). */
	private static int boxAt(BlockPos pos) {
		int best = -1;
		long bestVolume = Long.MAX_VALUE;
		for (int i = 0; i + 5 < boxes.length; i += 6) {
			if (pos.getX() >= boxes[i] && pos.getY() >= boxes[i + 1] && pos.getZ() >= boxes[i + 2] && pos.getX() <= boxes[i + 3]
					&& pos.getY() <= boxes[i + 4] && pos.getZ() <= boxes[i + 5]) {
				long volume = (long) (boxes[i + 3] - boxes[i] + 1) * (boxes[i + 4] - boxes[i + 1] + 1) * (boxes[i + 5] - boxes[i + 2] + 1);
				if (volume < bestVolume) {
					best = i;
					bestVolume = volume;
				}
			}
		}
		return best;
	}

	/**
	 * Left click on a block. Returns true when it is glued and the glue is in hand: the glue comes off
	 * and the block is not hit.
	 */
	public static boolean attack(BlockPos pos, boolean first) {
		if (!active() || boxAt(pos) < 0) {
			return false;
		}
		if (first && removeCooldown == 0) {
			removeCooldown = 6;
			ClientPlayNetworking.send(new ShipPayloads.GlueRemove(pos.getX(), pos.getY(), pos.getZ()));
		}
		return true;
	}

	static void submit(LevelRenderContext ctx) {
		if (!active()) {
			return;
		}
		Minecraft mc = Minecraft.getInstance();
		Vec3 cam = mc.gameRenderer.mainCamera().position();
		HitResult hit = mc.hitResult;
		BlockPos aimed = hit instanceof BlockHitResult b && hit.getType() == HitResult.Type.BLOCK ? b.getBlockPos() : null;
		int aimedBox = aimed == null || first != null ? -1 : boxAt(aimed);
		float width = mc.gameRenderer.gameRenderState().windowRenderState.appropriateLineWidth * 1.5f;
		PoseStack pose = ctx.poseStack();
		pose.pushPose();
		pose.translate(-cam.x, -cam.y, -cam.z);
		int[] b = boxes;
		BlockPos picked = first;
		ctx.submitNodeCollector().submitCustomGeometry(pose, RenderTypes.lines(), (p, vc) -> {
			for (int i = 0; i + 5 < b.length; i += 6) {
				box(p, vc, b[i], b[i + 1], b[i + 2], b[i + 3] + 1, b[i + 4] + 1, b[i + 5] + 1, i == aimedBox ? AIMED : GLUED, width);
			}
			if (picked != null) {
				BlockPos to = aimed != null ? aimed : picked;
				box(p, vc, Math.min(picked.getX(), to.getX()), Math.min(picked.getY(), to.getY()), Math.min(picked.getZ(), to.getZ()),
						Math.max(picked.getX(), to.getX()) + 1, Math.max(picked.getY(), to.getY()) + 1, Math.max(picked.getZ(), to.getZ()) + 1, PICKING,
						width);
			}
		});
		pose.popPose();
	}

	private static void box(PoseStack.Pose p, VertexConsumer vc, float x0, float y0, float z0, float x1, float y1, float z1, int color, float width) {
		// Pushed out a hair so the lines sit over the blocks' faces.
		float e = 0.004f;
		x0 -= e;
		y0 -= e;
		z0 -= e;
		x1 += e;
		y1 += e;
		z1 += e;
		line(p, vc, x0, y0, z0, x1, y0, z0, color, width);
		line(p, vc, x0, y1, z0, x1, y1, z0, color, width);
		line(p, vc, x0, y0, z1, x1, y0, z1, color, width);
		line(p, vc, x0, y1, z1, x1, y1, z1, color, width);
		line(p, vc, x0, y0, z0, x0, y1, z0, color, width);
		line(p, vc, x1, y0, z0, x1, y1, z0, color, width);
		line(p, vc, x0, y0, z1, x0, y1, z1, color, width);
		line(p, vc, x1, y0, z1, x1, y1, z1, color, width);
		line(p, vc, x0, y0, z0, x0, y0, z1, color, width);
		line(p, vc, x1, y0, z0, x1, y0, z1, color, width);
		line(p, vc, x0, y1, z0, x0, y1, z1, color, width);
		line(p, vc, x1, y1, z0, x1, y1, z1, color, width);
	}

	private static void line(PoseStack.Pose p, VertexConsumer vc, float x0, float y0, float z0, float x1, float y1, float z1, int color, float width) {
		float nx = x1 - x0, ny = y1 - y0, nz = z1 - z0;
		float len = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
		nx /= len;
		ny /= len;
		nz /= len;
		vc.addVertex(p, x0, y0, z0).setColor(color).setNormal(p, nx, ny, nz).setLineWidth(width);
		vc.addVertex(p, x1, y1, z1).setColor(color).setNormal(p, nx, ny, nz).setLineWidth(width);
	}
}
