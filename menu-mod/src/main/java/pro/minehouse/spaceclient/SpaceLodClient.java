package pro.minehouse.spaceclient;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.world.phys.Vec3;

/**
 * The planets from afar as the server sees them, like the Voxy mod (Timur 30.11: «LOD можно сделать по примеру
 * мода Voxy»): every section round a planet as 4×4×4 voxels of 4 blocks in its blocks' map colour, what players
 * built included ({@link ShipPayloads.Lod}, from space-mod's SpaceLod). A section's voxels are drawn only while
 * its real blocks are not, so as the chunks come in they take over section by section.
 */
final class SpaceLodClient {
	private static final int VOXEL = 4;
	/** Per face: 4 corners (x y z, from the section's corner), r g b already lit, the face's Direction. */
	private static final int FACE = 16;
	private static final Map<Long, int[]> DATA = new HashMap<>();
	private static final Map<Long, float[]> MESH = new HashMap<>();
	private static final Set<Long> STALE = new HashSet<>();

	private SpaceLodClient() {
	}

	static void receive(ShipPayloads.Lod lod) {
		if (lod.reset()) {
			DATA.clear();
			MESH.clear();
			STALE.clear();
		}
		long[] keys = lod.sections();
		for (int i = 0; i < keys.length; i++) {
			int[] v = new int[64];
			boolean any = false;
			for (int k = 0; k < 64; k++) {
				v[k] = lod.colours()[i * 64 + k];
				any |= v[k] != 0;
			}
			if (any) {
				DATA.put(keys[i], v);
			} else {
				DATA.remove(keys[i]);
			}
			// It and its neighbours: their faces against it may show or hide now.
			STALE.add(keys[i]);
			for (Direction d : Direction.values()) {
				STALE.add(SectionPos.offset(keys[i], d));
			}
		}
	}

	static void clear() {
		DATA.clear();
		MESH.clear();
		STALE.clear();
		COLOURS.clear();
	}

	static boolean has() {
		return !DATA.isEmpty();
	}

	/** Draws every section with voxels whose real blocks are not drawn; {@code cam} the eye. */
	static void draw(PoseStack.Pose pose, VertexConsumer vc, Vec3 cam) {
		Minecraft mc = Minecraft.getInstance();
		if (mc.levelRenderer == null) {
			return;
		}
		for (long s : STALE) {
			float[] mesh = mesh(s);
			if (mesh == null) {
				MESH.remove(s);
			} else {
				MESH.put(s, mesh);
			}
		}
		STALE.clear();
		// A section counts as drawn from 30 % of its fade-in: wait for the whole fade before giving it up.
		long fade = (long) (mc.options.chunkSectionFadeInTime().get() * 1000 / 0.3);
		BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
		for (Map.Entry<Long, float[]> e : MESH.entrySet()) {
			long s = e.getKey();
			int ox = SectionPos.sectionToBlockCoord(SectionPos.x(s)), oy = SectionPos.sectionToBlockCoord(SectionPos.y(s)),
					oz = SectionPos.sectionToBlockCoord(SectionPos.z(s));
			if (mc.levelRenderer.isSectionCompiledAndVisible(at.set(ox + 8, oy + 8, oz + 8), fade)) {
				continue;
			}
			float[] m = e.getValue();
			float cx = (float) (cam.x - ox), cy = (float) (cam.y - oy), cz = (float) (cam.z - oz);
			for (int f = 0; f < m.length; f += FACE) {
				Direction d = Direction.from3DDataValue((int) m[f + 15]);
				// Only faces turned to the eye.
				if ((cx - m[f]) * d.getStepX() + (cy - m[f + 1]) * d.getStepY() + (cz - m[f + 2]) * d.getStepZ() <= 0) {
					continue;
				}
				for (int c = 0; c < 12; c += 3) {
					vc.addVertex(pose, m[f + c] - cx, m[f + c + 1] - cy, m[f + c + 2] - cz).setColor(m[f + 12], m[f + 13], m[f + 14], 1f);
				}
			}
		}
	}

	/** The faces of section s's voxels that have no voxel against them, or null if it has none. */
	private static float[] mesh(long s) {
		int[] v = DATA.get(s);
		if (v == null) {
			return null;
		}
		float[] out = new float[64 * 6 * FACE];
		int n = 0;
		for (int vx = 0; vx < 4; vx++) {
			for (int vy = 0; vy < 4; vy++) {
				for (int vz = 0; vz < 4; vz++) {
					int id = v[(vx * 4 + vy) * 4 + vz];
					if (id == 0) {
						continue;
					}
					int colour = colour(id - 1);
					float jitter = 1 + (float) (((vx * 73856093) ^ (vy * 19349663) ^ (vz * 83492791) ^ (int) s) & 15) / 15f * 0.08f - 0.04f;
					float r = (colour >> 16 & 255) / 255f * jitter, g = (colour >> 8 & 255) / 255f * jitter, b = (colour & 255) / 255f * jitter;
					for (Direction d : Direction.values()) {
						if (solid(s, vx + d.getStepX(), vy + d.getStepY(), vz + d.getStepZ())) {
							continue;
						}
						n = face(out, n, vx * VOXEL, vy * VOXEL, vz * VOXEL, d, r, g, b);
					}
				}
			}
		}
		return n == 0 ? null : java.util.Arrays.copyOf(out, n);
	}

	/** Whether the voxel at vx vy vz of section s (out of 0..3: in the section next to it) is there. */
	private static boolean solid(long s, int vx, int vy, int vz) {
		int dx = Math.floorDiv(vx, 4), dy = Math.floorDiv(vy, 4), dz = Math.floorDiv(vz, 4);
		int[] v = DATA.get(dx == 0 && dy == 0 && dz == 0 ? s : SectionPos.offset(s, dx, dy, dz));
		return v != null && v[(Math.floorMod(vx, 4) * 4 + Math.floorMod(vy, 4)) * 4 + Math.floorMod(vz, 4)] != 0;
	}

	private static final Map<Integer, Integer> COLOURS = new HashMap<>();

	/** A block state's colour from afar: the average of its particle texture's opaque pixels (0xRRGGBB). */
	static int colour(int stateId) {
		return COLOURS.computeIfAbsent(stateId, id -> {
			Minecraft mc = Minecraft.getInstance();
			net.minecraft.world.level.block.state.BlockState state = net.minecraft.world.level.block.Block.stateById(id);
			try {
				net.minecraft.resources.Identifier name = mc.getModelManager().getBlockStateModelSet().getParticleMaterial(state).sprite().contents().name();
				var res = mc.getResourceManager().getResource(name.withPath(p -> "textures/" + p + ".png"));
				if (res.isPresent()) {
					try (var in = res.get().open(); com.mojang.blaze3d.platform.NativeImage img = com.mojang.blaze3d.platform.NativeImage.read(in)) {
						int w = img.getWidth(), h = Math.min(img.getHeight(), w);
						long r = 0, g = 0, b = 0, n = 0;
						for (int x = 0; x < w; x++) {
							for (int y = 0; y < h; y++) {
								int p = img.getPixel(x, y);
								if ((p >>> 24) < 128) {
									continue;
								}
								r += p >> 16 & 255;
								g += p >> 8 & 255;
								b += p & 255;
								n++;
							}
						}
						if (n > 0) {
							int c = (int) (r / n) << 16 | (int) (g / n) << 8 | (int) (b / n);
							// Grass, leaves, water: their grey texture is tinted by the biome; a plain green or blue then.
							int tint = state.getBlock() == net.minecraft.world.level.block.Blocks.WATER ? 0x3F76E4
									: state.is(net.minecraft.tags.BlockTags.LEAVES) || state.getBlock() == net.minecraft.world.level.block.Blocks.GRASS_BLOCK ? 0x79C05A : -1;
							return tint == -1 ? c : multiply(c, tint);
						}
					}
				}
			} catch (Exception e) {
				// a texture that can't be read: its map colour
			}
			return state.getMapColor(mc.level, BlockPos.ZERO).col;
		});
	}

	private static int multiply(int a, int b) {
		return ((a >> 16 & 255) * (b >> 16 & 255) / 255) << 16 | ((a >> 8 & 255) * (b >> 8 & 255) / 255) << 8 | (a & 255) * (b & 255) / 255;
	}

	/** The face of the voxel at x y z (its low corner, from the section's) toward d, lit like a block's face. */
	private static int face(float[] out, int n, float x, float y, float z, Direction d, float r, float g, float b) {
		// As the game shades a block's faces, so the voxels pass into the real blocks unnoticed.
		float light = switch (d) {
			case UP -> 1f;
			case DOWN -> 0.5f;
			case NORTH, SOUTH -> 0.8f;
			case WEST, EAST -> 0.6f;
		};
		float s = VOXEL;
		float[][] c = switch (d) {
			case DOWN -> new float[][] { { x, y, z }, { x + s, y, z }, { x + s, y, z + s }, { x, y, z + s } };
			case UP -> new float[][] { { x, y + s, z }, { x, y + s, z + s }, { x + s, y + s, z + s }, { x + s, y + s, z } };
			case NORTH -> new float[][] { { x, y, z }, { x, y + s, z }, { x + s, y + s, z }, { x + s, y, z } };
			case SOUTH -> new float[][] { { x, y, z + s }, { x + s, y, z + s }, { x + s, y + s, z + s }, { x, y + s, z + s } };
			case WEST -> new float[][] { { x, y, z }, { x, y, z + s }, { x, y + s, z + s }, { x, y + s, z } };
			case EAST -> new float[][] { { x + s, y, z }, { x + s, y + s, z }, { x + s, y + s, z + s }, { x + s, y, z + s } };
		};
		for (int i = 0; i < 4; i++) {
			out[n + i * 3] = c[i][0];
			out[n + i * 3 + 1] = c[i][1];
			out[n + i * 3 + 2] = c[i][2];
		}
		out[n + 12] = Math.min(1, r * light);
		out[n + 13] = Math.min(1, g * light);
		out[n + 14] = Math.min(1, b * light);
		out[n + 15] = d.get3DDataValue();
		return n + FACE;
	}
}
