package pro.minehouse.spaceclient;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;


import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.color.block.BlockTintSource;
import net.minecraft.client.model.geom.builders.UVPair;
import net.minecraft.client.renderer.block.BlockStateModelSet;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Ships of the Space mod (mods/space-mod), for players with this mod: one model of all the ship's
 * blocks, drawn every frame where the ship's root display is, turned by the ship's own turn eased
 * between ticks. The block displays that model replaces are not drawn (blocks with their own
 * renderer, chests and such, still are). Riding a ship, the camera turns along with it.
 */
public final class ShipClient {
	/** Floats per vertex: x, y, z, u, v. */
	private static final int F = 5;
	/** Like the root display's teleport duration, so the turn keeps up with the move. */
	private static final int TURN_STEPS = 3;
	private static final Direction[] DIRS = { null, Direction.DOWN, Direction.UP, Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST };

	record Quad(float[] xyzuv, int color, int emission) {
	}

	static final class Ship {
		final ShipPayloads.Shape shape;
		final List<Quad> solid = new ArrayList<>();
		final List<Quad> translucent = new ArrayList<>();
		final Set<Integer> hidden = new HashSet<>();
		/** How far a block of it is from its middle, at most. */
		double radius;
		float yawO;
		float yaw;
		float target;
		int steps;

		Ship(ShipPayloads.Shape shape) {
			this.shape = shape;
			this.yawO = this.yaw = this.target = shape.yaw();
		}

		float yaw(float partial) {
			return yawO + Mth.wrapDegrees(yaw - yawO) * partial;
		}
	}

	private static final Map<Integer, Ship> SHIPS = new HashMap<>();
	/** The ship turn the camera last followed, by ship, while riding one. */
	private static int ridingShip = -1;
	private static float ridingYaw;

	private ShipClient() {
	}

	// ------------------------------------------------------------------ packets

	static void receive(ShipPayloads.Shape shape) {
		SHIPS.put(shape.id(), build(shape));
	}

	static void receive(ShipPayloads.Turn turn) {
		Ship s = SHIPS.get(turn.id());
		if (s != null) {
			s.target = turn.yaw();
			s.steps = TURN_STEPS;
		}
	}

	static void receive(ShipPayloads.Gone gone) {
		SHIPS.remove(gone.id());
	}

	static void clear() {
		SHIPS.clear();
		ridingShip = -1;
	}

	static int ships() {
		return SHIPS.size();
	}

	// ------------------------------------------------------------------ the model

	static Ship build(ShipPayloads.Shape shape) {
		Ship ship = new Ship(shape);
		int[] p = shape.parts();
		int n = p.length / 4;
		Map<BlockPos, BlockState> at = new HashMap<>();
		for (int i = 0; i < n; i++) {
			at.put(new BlockPos(p[i * 4], p[i * 4 + 1], p[i * 4 + 2]), Block.stateById(p[i * 4 + 3]));
		}
		Minecraft mc = Minecraft.getInstance();
		BlockStateModelSet models = mc.getModelManager().getBlockStateModelSet();
		RandomSource random = RandomSource.create();
		List<BlockStateModelPart> modelParts = new ArrayList<>();
		BlockState air = Blocks.AIR.defaultBlockState();
		for (int i = 0; i < n; i++) {
			BlockPos rel = new BlockPos(p[i * 4], p[i * 4 + 1], p[i * 4 + 2]);
			BlockState state = at.get(rel);
			ship.radius = Math.max(ship.radius, Math.sqrt(rel.distSqr(BlockPos.ZERO)) + 1);
			if (state.isAir() || drawnApart(state)) {
				continue;
			}
			if (i < shape.displays().length) {
				ship.hidden.add(shape.displays()[i]);
			}
			BlockStateModel model = models.get(state);
			random.setSeed(state.getSeed(rel));
			modelParts.clear();
			model.collectParts(random, modelParts);
			// Block corner in ship space: the ship's position is the middle of the helm's floor.
			float ox = rel.getX() - 0.5f, oy = rel.getY(), oz = rel.getZ() - 0.5f;
			for (BlockStateModelPart part : modelParts) {
				for (Direction dir : DIRS) {
					List<BakedQuad> quads = part.getQuads(dir);
					if (quads.isEmpty()) {
						continue;
					}
					if (dir != null && !Block.shouldRenderFace(state, at.getOrDefault(rel.relative(dir), air), dir)) {
						continue;
					}
					for (BakedQuad quad : quads) {
						BakedQuad.MaterialInfo info = quad.materialInfo();
						int tint = info.isTinted() ? tint(mc, state, info.tintIndex()) : 0xFFFFFF;
						float[] xyzuv = new float[4 * F];
						for (int k = 0; k < 4; k++) {
							var v = quad.position(k);
							long uv = quad.packedUV(k);
							xyzuv[k * F] = ox + v.x();
							xyzuv[k * F + 1] = oy + v.y();
							xyzuv[k * F + 2] = oz + v.z();
							xyzuv[k * F + 3] = UVPair.unpackU(uv);
							xyzuv[k * F + 4] = UVPair.unpackV(uv);
						}
						Quad q = new Quad(xyzuv, shade(tint, quad.direction()), Math.max(info.lightEmission(), state.getLightEmission()));
						(info.layer() == ChunkSectionLayer.TRANSLUCENT ? ship.translucent : ship.solid).add(q);
					}
				}
			}
		}
		return ship;
	}

	/**
	 * Blocks drawn by their block entity's renderer (their block model is empty): the server shows them
	 * as item displays, which stay. Must match Ship.drawnAsItem in the Space mod.
	 */
	static boolean drawnApart(BlockState state) {
		return state.getBlock() instanceof net.minecraft.world.level.block.AbstractChestBlock<?>
				|| state.getBlock() instanceof net.minecraft.world.level.block.ShulkerBoxBlock
				|| state.getBlock() instanceof net.minecraft.world.level.block.BedBlock
				|| state.getBlock() instanceof net.minecraft.world.level.block.SignBlock
				|| state.getBlock() instanceof net.minecraft.world.level.block.AbstractBannerBlock
				|| state.getBlock() instanceof net.minecraft.world.level.block.AbstractSkullBlock
				|| state.getBlock() instanceof net.minecraft.world.level.block.DecoratedPotBlock
				|| state.getBlock() instanceof net.minecraft.world.level.block.BellBlock;
	}

	private static int tint(Minecraft mc, BlockState state, int index) {
		try {
			BlockTintSource source = mc.getBlockColors().getTintSource(state, index);
			return source == null ? 0xFFFFFF : source.color(state) & 0xFFFFFF;
		} catch (RuntimeException e) {
			return 0xFFFFFF;
		}
	}

	/** The terrain's shading by face, baked in (as {@code PortalWindows} does: the entity shader gets one upward normal). */
	private static int shade(int rgb, Direction dir) {
		float s = dir == null ? 1f : switch (dir) {
			case DOWN -> 0.5f;
			case UP -> 1f;
			case NORTH, SOUTH -> 0.8f;
			case WEST, EAST -> 0.6f;
		};
		int r = (int) ((rgb >> 16 & 255) * s), g = (int) ((rgb >> 8 & 255) * s), b = (int) ((rgb & 255) * s);
		return 0xFF000000 | r << 16 | g << 8 | b;
	}

	// ------------------------------------------------------------------ every tick

	static void tick(Minecraft mc) {
		if (mc.level == null) {
			if (!SHIPS.isEmpty()) {
				clear();
			}
			return;
		}
		for (Ship s : SHIPS.values()) {
			s.yawO = s.yaw;
			if (s.steps > 0) {
				s.yaw = Mth.wrapDegrees(s.yaw + Mth.wrapDegrees(s.target - s.yaw) / s.steps);
				s.steps--;
			}
		}
	}

	/** The ship displays this model draws instead. */
	public static boolean hidden(Entity e) {
		if (SHIPS.isEmpty()) {
			return false;
		}
		for (Ship s : SHIPS.values()) {
			if (s.hidden.contains(e.getId())) {
				return true;
			}
		}
		return false;
	}

	/** The ship a rider sits on: the nearest one round its seat, if any. */
	private static Ship carrying(Minecraft mc, Entity rider, float partial) {
		Entity seat = rider.getVehicle();
		if (seat == null || mc.level == null) {
			return null;
		}
		Vec3 at = seat.getPosition(partial);
		Ship best = null;
		double bestD = Double.MAX_VALUE;
		for (Ship s : SHIPS.values()) {
			Entity root = mc.level.getEntity(s.shape.root());
			if (root == null) {
				continue;
			}
			double d = root.getPosition(partial).distanceTo(at);
			if (d <= s.radius + 1 && d < bestD) {
				best = s;
				bestD = d;
			}
		}
		return best;
	}

	/**
	 * Before the camera takes the player's view: riding a ship, the player turns as much as the ship
	 * turned since the last frame, so the view swings round with it.
	 */
	public static void followTurn(Entity camera, float partial) {
		Minecraft mc = Minecraft.getInstance();
		if (!(camera instanceof Player player) || player != mc.player) {
			return;
		}
		Ship s = SHIPS.isEmpty() ? null : carrying(mc, player, partial);
		if (s == null) {
			ridingShip = -1;
			return;
		}
		float now = s.yaw(partial);
		if (ridingShip == s.shape.id()) {
			float d = Mth.wrapDegrees(now - ridingYaw);
			if (d != 0 && Math.abs(d) < 45) {
				player.setYRot(player.getYRot() + d);
				player.yRotO += d;
				player.setYHeadRot(player.getYHeadRot() + d);
				player.yHeadRotO += d;
			}
		}
		ridingShip = s.shape.id();
		ridingYaw = now;
	}

	// ------------------------------------------------------------------ every frame

	static void submit(LevelRenderContext ctx) {
		Minecraft mc = Minecraft.getInstance();
		if (SHIPS.isEmpty() || mc.level == null) {
			return;
		}
		float partial = mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);
		Vec3 cam = mc.gameRenderer.mainCamera().position();
		PoseStack pose = ctx.poseStack();
		for (Ship s : SHIPS.values()) {
			Entity root = mc.level.getEntity(s.shape.root());
			if (root == null) {
				continue;
			}
			Vec3 at = root.getPosition(partial);
			BlockPos lightAt = BlockPos.containing(at.x, at.y + 0.5, at.z);
			int sky = mc.level.getBrightness(LightLayer.SKY, lightAt);
			// Light up there may not be worked out yet on this client: open sky is full sky light.
			if (sky == 0 && lightAt.getY() >= mc.level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, lightAt.getX(), lightAt.getZ())
					&& mc.level.dimensionType().hasSkyLight()) {
				sky = 15;
			}
			int block = mc.level.getBrightness(LightLayer.BLOCK, lightAt);
			final int skyLight = sky;
			pose.pushPose();
			pose.translate(at.x - cam.x, at.y - cam.y, at.z - cam.z);
			pose.mulPose(new org.joml.Matrix4f().rotateY(-s.yaw(partial) * Mth.DEG_TO_RAD));
			ctx.submitNodeCollector().submitCustomGeometry(pose, RenderTypes.entityCutoutCull(TextureAtlas.LOCATION_BLOCKS),
					(p, vc) -> draw(p, vc, s.solid, skyLight, block));
			if (!s.translucent.isEmpty()) {
				ctx.submitNodeCollector().submitCustomGeometry(pose, RenderTypes.entityTranslucentCull(TextureAtlas.LOCATION_BLOCKS),
						(p, vc) -> draw(p, vc, s.translucent, skyLight, block));
			}
			pose.popPose();
		}
	}

	private static void draw(PoseStack.Pose p, VertexConsumer vc, List<Quad> quads, int sky, int block) {
		for (Quad q : quads) {
			float[] a = q.xyzuv();
			int light = LightCoordsUtil.pack(Math.max(block, q.emission()), sky);
			for (int i = 0; i < 4; i++) {
				vc.addVertex(p, a[i * F], a[i * F + 1], a[i * F + 2]).setColor(q.color()).setUv(a[i * F + 3], a[i * F + 4])
						.setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(p, 0, 1, 0);
			}
		}
	}
}
