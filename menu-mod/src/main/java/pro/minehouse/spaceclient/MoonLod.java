package pro.minehouse.spaceclient;

import org.joml.Vector3f;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * The Moon from further than its chunks are drawn (Timur 30.11: «может мы реальные LOD сделаем»): its real
 * relief, in columns {@link #CELL} blocks wide, at its real place, wherever the real blocks are not drawn (yet).
 * The relief is worked out here the same way the server makes the Moon's blocks (space-mod's SpaceGenerator:
 * {@link #height}, {@link #colour} must stay the same as its height and block), so the columns stand where the
 * blocks will be, and as the chunks come in they take over cell by cell, with no hole between.
 */
final class MoonLod {
	/** Blocks a column. */
	static final int CELL = 4;
	static final int HALF = ShipPhysics.Planets.MOON.half();
	static final int GRID = 2 * HALF / CELL;
	static final int RELIEF = 20;
	private static final Vec3 MOON = SpaceSky.MOON;

	/** Per face and cell: the ground's height over the cube (whole blocks), and its colour. */
	private static final int[][] HEIGHT = new int[6][GRID * GRID];
	private static final float[][] COLOUR = new float[6][GRID * GRID * 3];
	private static final float[][] CRATERS;

	static {
		java.util.Random r = new java.util.Random(0x4D6F6F6EL);
		CRATERS = new float[16][];
		for (int i = 0; i < CRATERS.length; i++) {
			float radius = i < 3 ? 18 + r.nextFloat() * 8 : 5 + r.nextFloat() * r.nextFloat() * 14;
			int f = r.nextInt(6);
			Vector3f p = surface(f, (r.nextFloat() * 2 - 1) * (HALF - 8), (r.nextFloat() * 2 - 1) * (HALF - 8));
			CRATERS[i] = new float[] { p.x, p.y, p.z, radius, radius * (0.28f + r.nextFloat() * 0.12f) };
		}
		for (int f = 0; f < 6; f++) {
			for (int i = 0; i < GRID; i++) {
				for (int j = 0; j < GRID; j++) {
					Vector3f p = surface(f, -HALF + (i + 0.5) * CELL, -HALF + (j + 0.5) * CELL);
					int k = i * GRID + j;
					HEIGHT[f][k] = (int) Math.round(height(p));
					float[] c = colour(p);
					float jitter = (float) (1 + hash(f, i, j, 31) * 0.05);
					for (int q = 0; q < 3; q++) {
						COLOUR[f][k * 3 + q] = Mth.clamp(c[q] * jitter, 0, 1);
					}
				}
			}
		}
	}

	private MoonLod() {
	}

	/** Draws the columns whose real blocks are not drawn; {@code cam} the eye. */
	static void draw(PoseStack.Pose pose, VertexConsumer vc, Vec3 cam) {
		// What the server sent of the real blocks (built ones too) beats working the ground out here.
		if (SpaceLodClient.has()) {
			SpaceLodClient.draw(pose, vc, cam);
			return;
		}
		Minecraft mc = Minecraft.getInstance();
		if (mc.levelRenderer == null) {
			return;
		}
		// A section counts as drawn from 30 % of its fade-in: wait for the whole fade before giving the cell up.
		long fade = (long) (mc.options.chunkSectionFadeInTime().get() * 1000 / 0.3);
		Vec3 eye = cam.subtract(MOON);
		BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
		double[] q = new double[12];
		for (int f = 0; f < 6; f++) {
			Vector3f n = ShipPhysics.Cube.n(f), u = ShipPhysics.Cube.u(f), v = ShipPhysics.Cube.v(f);
			// A face well behind the Moon from the eye can't show (its ground stands out radially at most RELIEF).
			if (eye.x * n.x + eye.y * n.y + eye.z * n.z < -HALF) {
				continue;
			}
			int[] h = HEIGHT[f];
			float[] col = COLOUR[f];
			for (int i = 0; i < GRID; i++) {
				for (int j = 0; j < GRID; j++) {
					int k = i * GRID + j;
					double x0 = -HALF + i * CELL, z0 = -HALF + j * CELL, x1 = x0 + CELL, z1 = z0 + CELL, top = HALF + h[k];
					// The ground stands out along the line from the Moon's middle (SpaceGenerator.depth): its top block.
					double s = (top - 0.5) / HALF, cx = x0 + CELL / 2.0, cz = z0 + CELL / 2.0;
					at.set(MOON.x + (n.x * HALF + u.x * cx + v.x * cz) * s, MOON.y + (n.y * HALF + u.y * cx + v.y * cz) * s,
							MOON.z + (n.z * HALF + u.z * cx + v.z * cz) * s);
					if (mc.levelRenderer.isSectionCompiledAndVisible(at, fade)) {
						continue;
					}
					float r = col[k * 3], g = col[k * 3 + 1], b = col[k * 3 + 2];
					put(q, 0, n, u, v, x0, z0, top);
					put(q, 3, n, u, v, x0, z1, top);
					put(q, 6, n, u, v, x1, z1, top);
					put(q, 9, n, u, v, x1, z0, top);
					quad(pose, vc, cam, q, n.x, n.y, n.z, r, g, b);
					// walls down to the lower neighbours, and at the face's rim down under the relief
					float dr = r * 0.85f, dg = g * 0.85f, db = b * 0.85f;
					int low = -RELIEF - 1;
					wall(pose, vc, cam, q, n, u, v, x0, z0, x0, z1, HALF + (i > 0 ? h[k - GRID] : low), top, -u.x, -u.y, -u.z, dr, dg, db);
					wall(pose, vc, cam, q, n, u, v, x1, z1, x1, z0, HALF + (i < GRID - 1 ? h[k + GRID] : low), top, u.x, u.y, u.z, dr, dg, db);
					wall(pose, vc, cam, q, n, u, v, x1, z0, x0, z0, HALF + (j > 0 ? h[k - 1] : low), top, -v.x, -v.y, -v.z, dr, dg, db);
					wall(pose, vc, cam, q, n, u, v, x0, z1, x1, z1, HALF + (j < GRID - 1 ? h[k + 1] : low), top, v.x, v.y, v.z, dr, dg, db);
				}
			}
		}
	}

	/** Into q at o: face f's point x, z stood out to {@code up} from the Moon's middle (along the line from it). */
	private static void put(double[] q, int o, Vector3f n, Vector3f u, Vector3f v, double x, double z, double up) {
		double s = up / HALF;
		q[o] = MOON.x + (n.x * HALF + u.x * x + v.x * z) * s;
		q[o + 1] = MOON.y + (n.y * HALF + u.y * x + v.y * z) * s;
		q[o + 2] = MOON.z + (n.z * HALF + u.z * x + v.z * z) * s;
	}

	/** The wall along the edge (xa, za)-(xb, zb) from {@code low} up to {@code high}, facing about {@code o}. */
	private static void wall(PoseStack.Pose pose, VertexConsumer vc, Vec3 cam, double[] q, Vector3f n, Vector3f u, Vector3f v, double xa, double za,
			double xb, double zb, double low, double high, float ox, float oy, float oz, float r, float g, float b) {
		if (low >= high) {
			return;
		}
		put(q, 0, n, u, v, xa, za, low);
		put(q, 3, n, u, v, xb, zb, low);
		put(q, 6, n, u, v, xb, zb, high);
		put(q, 9, n, u, v, xa, za, high);
		quad(pose, vc, cam, q, ox, oy, oz, r, g, b);
	}

	/** The quad q, if its side out (the one about {@code o}) is turned to the eye, lit like a block's face. */
	private static void quad(PoseStack.Pose pose, VertexConsumer vc, Vec3 cam, double[] q, float ox, float oy, float oz, float r, float g, float b) {
		double ax = q[3] - q[0], ay = q[4] - q[1], az = q[5] - q[2], bx = q[9] - q[0], by = q[10] - q[1], bz = q[11] - q[2];
		double nx = ay * bz - az * by, ny = az * bx - ax * bz, nz = ax * by - ay * bx;
		if (nx * ox + ny * oy + nz * oz < 0) {
			nx = -nx;
			ny = -ny;
			nz = -nz;
		}
		if ((q[0] - cam.x) * nx + (q[1] - cam.y) * ny + (q[2] - cam.z) * nz >= 0) {
			return;
		}
		double l = Math.sqrt(nx * nx + ny * ny + nz * nz);
		double sun = (nx * SpaceSky.SUN.x + ny * SpaceSky.SUN.y + nz * SpaceSky.SUN.z) / l;
		float light = (float) (0.22 + 0.78 * Math.max(0, sun));
		r *= light;
		g *= light;
		b *= light;
		for (int o = 0; o < 12; o += 3) {
			vc.addVertex(pose, (float) (q[o] - cam.x), (float) (q[o + 1] - cam.y), (float) (q[o + 2] - cam.z)).setColor(r, g, b, 1f);
		}
	}

	/**
	 * Whether the ray from the eye ({@code cam}) along x, y, z goes through the Moon: its cube with all the relief,
	 * or from within that (on the ground) the cube under all the relief.
	 */
	static boolean hides(Vec3 cam, double x, double y, double z) {
		double ox = cam.x - MOON.x, oy = cam.y - MOON.y, oz = cam.z - MOON.z;
		double s = Math.max(Math.abs(ox), Math.max(Math.abs(oy), Math.abs(oz))) < HALF + RELIEF ? HALF - RELIEF : HALF + RELIEF;
		double t0 = 0, t1 = Double.MAX_VALUE;
		double[] o = { ox, oy, oz }, d = { x, y, z };
		for (int a = 0; a < 3; a++) {
			if (Math.abs(d[a]) < 1e-9) {
				if (Math.abs(o[a]) > s) {
					return false;
				}
				continue;
			}
			double ta = (-s - o[a]) / d[a], tb = (s - o[a]) / d[a];
			t0 = Math.max(t0, Math.min(ta, tb));
			t1 = Math.min(t1, Math.max(ta, tb));
			if (t0 > t1) {
				return false;
			}
		}
		return true;
	}

	// ------------------------------------------------------------------ the relief: as SpaceGenerator makes it

	static Vector3f surface(int f, double x, double z) {
		return ShipPhysics.Cube.n(f).mul(HALF).add(ShipPhysics.Cube.u(f).mul((float) x)).add(ShipPhysics.Cube.v(f).mul((float) z));
	}

	private static double field(Vector3f p, double scale, int salt) {
		return noise(p.x / scale, p.y / scale, p.z / scale, salt);
	}

	private static double craters(Vector3f p, boolean[] floor) {
		double h = 0;
		for (float[] c : CRATERS) {
			double dx = p.x - c[0], dy = p.y - c[1], dz = p.z - c[2];
			double r = Math.sqrt(dx * dx + dy * dy + dz * dz) / c[3];
			if (r > 1.8) {
				continue;
			}
			if (r < 1) {
				h -= c[4] * (1 - r * r);
				if (r < 0.75 && floor != null) {
					floor[0] = true;
				}
			}
			double rim = (r - 1) / 0.28;
			h += c[4] * 0.38 * Math.exp(-rim * rim);
		}
		return h;
	}

	static double height(Vector3f p) {
		double hills = field(p, 40, 1) * 9 + field(p, 18, 2) * 4 + field(p, 7, 3) * 1.5;
		return Mth.clamp(hills + craters(p, null), -RELIEF, RELIEF);
	}

	/** The top block's colour (SpaceGenerator's block at depth 0), as its texture looks from afar. */
	private static float[] colour(Vector3f p) {
		boolean[] floor = new boolean[1];
		craters(p, floor);
		if (floor[0]) {
			return field(p, 3, 7) > 0.35 ? rgb(0x2A2429) : rgb(0x4B4B51);
		}
		double patch = field(p, 14, 5) + field(p, 4, 6) * 0.35;
		if (patch > 0.42) {
			return rgb(0xDEDFDA);
		}
		if (patch < -0.55) {
			return rgb(0x837F7E);
		}
		return field(p, 6, 8) > 0.1 ? rgb(0x888888) : rgb(0x6C6D66);
	}

	private static float[] rgb(int c) {
		return new float[] { (c >> 16 & 255) / 255f, (c >> 8 & 255) / 255f, (c & 255) / 255f };
	}

	private static double noise(double x, double y, double z, int salt) {
		int ix = Mth.floor(x), iy = Mth.floor(y), iz = Mth.floor(z);
		double fx = x - ix, fy = y - iy, fz = z - iz;
		fx = fx * fx * (3 - 2 * fx);
		fy = fy * fy * (3 - 2 * fy);
		fz = fz * fz * (3 - 2 * fz);
		double v = 0;
		for (int dx = 0; dx <= 1; dx++) {
			for (int dy = 0; dy <= 1; dy++) {
				for (int dz = 0; dz <= 1; dz++) {
					double w = (dx == 0 ? 1 - fx : fx) * (dy == 0 ? 1 - fy : fy) * (dz == 0 ? 1 - fz : fz);
					v += w * hash(ix + dx, iy + dy, iz + dz, salt);
				}
			}
		}
		return v;
	}

	private static double hash(int x, int y, int z, int salt) {
		long h = x * 0x9E3779B97F4A7C15L ^ y * 0xC2B2AE3D27D4EB4FL ^ z * 0x165667B19E3779F9L ^ salt * 0x27D4EB2F165667C5L;
		h ^= h >>> 31;
		h *= 0xBF58476D1CE4E5B9L;
		h ^= h >>> 29;
		return ((h >>> 11) * 0x1.0p-53) * 2 - 1;
	}
}
