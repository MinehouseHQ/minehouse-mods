package pro.minehouse.spaceclient;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * The sky of space and of the Moon (Space mod, mods/space-mod, class Space): stars, the sun, and the planets as
 * pixel cubes (Timur 30.11: «кубические, по-майнкрафтовски», like his picture of an Earth cube with an ice cap
 * on top). In space the cubes hang where the server has them ({@link #HOME}, {@link #MOON} must match
 * Space.HOME and ShipPhysics.Planets). Space is one scene (Timur 30.11): the Moon is real blocks there, and its
 * picture is drawn only from further off than its chunks are; the Overworld is only a picture, flying into it
 * takes a ship home.
 *
 * <p>Drawn like the End opening's beam (riftclient.LimboBeams): debug quads, nothing written to depth, and
 * every vertex further than {@link #reach} pulled in along its ray to that distance, so a ball thousands of
 * blocks off sits on the screen where it really is and anything nearer (a ship, the ground) hides it. Only
 * the half of a ball that faces the eye is drawn.
 */
public final class SpaceSky {
	/** Middle and half the side of the Overworld's cube in space. */
	static final Vec3 HOME = new Vec3(0, -900, 0);
	static final double HOME_HALF = 600;
	/** The Moon, a cube of real blocks in space (ShipPhysics.Planets.MOON): drawn as a picture only from afar. */
	static final Vec3 MOON = new Vec3(ShipPhysics.Planets.MOON.x(), ShipPhysics.Planets.MOON.y(), ShipPhysics.Planets.MOON.z());
	static final double MOON_HALF = ShipPhysics.Planets.MOON.half();
	/** Where the light comes from in space. */
	static final Vec3 SUN = new Vec3(-0.55, 0.42, 0.72).normalize();

	private static final int STARS = 1400;
	/** Per star: direction x, y, z, size (radians), brightness, warmth. */
	private static final float[] STAR = new float[STARS * 6];

	static {
		java.util.Random r = new java.util.Random(0x53746172L);
		for (int i = 0; i < STARS; i++) {
			double z = r.nextDouble() * 2 - 1, t = r.nextDouble() * Math.PI * 2, h = Math.sqrt(1 - z * z);
			int o = i * 6;
			STAR[o] = (float) (h * Math.cos(t));
			STAR[o + 1] = (float) z;
			STAR[o + 2] = (float) (h * Math.sin(t));
			double b = r.nextDouble();
			STAR[o + 3] = (float) (0.0018 + 0.0035 * b * b);
			STAR[o + 4] = (float) (0.35 + 0.65 * Math.pow(r.nextDouble(), 2.5));
			STAR[o + 5] = (float) (r.nextDouble() * 2 - 1);
		}
	}

	private SpaceSky() {
	}

	static boolean inSpace(Minecraft mc) {
		return mc.level != null && "minehouse-space:space".equals(mc.level.dimension().identifier().toString());
	}

	/** Far things are drawn at most this far: behind nearly all the ground in view, in front of the far plane. */
	private static float reach(Minecraft mc) {
		return Math.max(64, Math.min(mc.options.getEffectiveRenderDistance() * 16 * 0.9f, 600));
	}

	static void submit(LevelRenderContext ctx) {
		Minecraft mc = Minecraft.getInstance();
		if (!inSpace(mc)) {
			return;
		}
		Vec3 cam = mc.gameRenderer.mainCamera().position();
		float reach = reach(mc);
		// Near enough that all of the Moon is in front of the far plane (4 × sight): its relief at its real place
		// wherever its chunks are not drawn (MoonLod; Timur 30.11: «может мы реальные LOD сделаем»), handing over
		// to the blocks chunk by chunk. Further: the picture, pulled in to reach.
		double sight = mc.options.getEffectiveRenderDistance() * 16;
		Vec3 m = MOON.subtract(cam);
		boolean lod = m.length() + (MOON_HALF + MoonLod.RELIEF) * 1.75 < sight * 3.8;
		Vec3 eye = lod ? cam : null;
		ctx.submitNodeCollector().submitCustomGeometry(ctx.poseStack(), RenderTypes.debugQuads(), (p, vc) -> {
			// debugQuads sorts its quads far to near before drawing (sortOnUpload) and writes no depth: the
			// planets go nearer than the stars and the sun, or the stars are drawn over them (Timur 30.11).
			// The Moon's relief can stand further off than they are: then what is behind it is left out.
			stars(p, vc, reach, eye);
			sun(p, vc, reach, eye);
			float planets = reach * 0.92f;
			cube(p, vc, HOME.subtract(cam), HOME_HALF, planets, true, 24, eye);
			if (lod) {
				MoonLod.draw(p, vc, cam);
			} else {
				cube(p, vc, m, MOON_HALF, planets * 0.99f, false, 16, null);
			}
		});
	}

	// ------------------------------------------------------------------ stars and the sun

	private static void stars(PoseStack.Pose p, VertexConsumer vc, float reach, Vec3 moonEye) {
		float d = reach * 0.98f;
		for (int i = 0; i < STARS; i++) {
			int o = i * 6;
			if (moonEye != null && MoonLod.hides(moonEye, STAR[o], STAR[o + 1], STAR[o + 2])) {
				continue;
			}
			float b = STAR[o + 4], warm = STAR[o + 5];
			float r = b * (0.85f + 0.15f * Math.max(0, warm)), g = b * 0.9f, bl = b * (0.85f + 0.15f * Math.max(0, -warm));
			billboard(p, vc, STAR[o], STAR[o + 1], STAR[o + 2], STAR[o + 3], d, r, g, bl, 1f);
		}
	}

	private static void sun(PoseStack.Pose p, VertexConsumer vc, float reach, Vec3 moonEye) {
		float d = reach * 0.97f;
		if (moonEye != null && MoonLod.hides(moonEye, SUN.x, SUN.y, SUN.z)) {
			return;
		}
		float x = (float) SUN.x, y = (float) SUN.y, z = (float) SUN.z;
		// the disc, then a glow fading out round it
		disc(p, vc, x, y, z, 0f, 0.022f, d, 1f, 0.98f, 0.9f, 1f, 1f);
		disc(p, vc, x, y, z, 0.022f, 0.035f, d, 1f, 0.92f, 0.75f, 0.55f, 0.18f);
		disc(p, vc, x, y, z, 0.035f, 0.12f, d, 1f, 0.85f, 0.6f, 0.18f, 0f);
	}

	/**
	 * A ring round the direction x, y, z between {@code from} and {@code to} radians, {@code d} away, its
	 * alpha going from {@code aIn} at the inner edge to {@code aOut} at the outer (from 0: a disc).
	 */
	private static void disc(PoseStack.Pose p, VertexConsumer vc, float x, float y, float z, float from, float to, float d, float r, float g,
			float b, float aIn, float aOut) {
		float ux, uy, uz;
		if (Math.abs(y) < 0.9f) {
			ux = -z;
			uy = 0;
			uz = x;
		} else {
			ux = 0;
			uy = z;
			uz = -y;
		}
		float ul = Mth.sqrt(ux * ux + uy * uy + uz * uz);
		ux /= ul;
		uy /= ul;
		uz /= ul;
		float vx = y * uz - z * uy, vy = z * ux - x * uz, vz = x * uy - y * ux;
		float cx = x * d, cy = y * d, cz = z * d;
		int n = 40;
		for (int i = 0; i < n; i++) {
			float a0 = (float) (i * Math.PI * 2 / n), a1 = (float) ((i + 1) * Math.PI * 2 / n);
			float c0 = Mth.cos(a0), s0 = Mth.sin(a0), c1 = Mth.cos(a1), s1 = Mth.sin(a1);
			float ri = from * d, ro = to * d;
			vc.addVertex(p, cx + (ux * c0 + vx * s0) * ri, cy + (uy * c0 + vy * s0) * ri, cz + (uz * c0 + vz * s0) * ri).setColor(r, g, b, aIn);
			vc.addVertex(p, cx + (ux * c0 + vx * s0) * ro, cy + (uy * c0 + vy * s0) * ro, cz + (uz * c0 + vz * s0) * ro).setColor(r, g, b, aOut);
			vc.addVertex(p, cx + (ux * c1 + vx * s1) * ro, cy + (uy * c1 + vy * s1) * ro, cz + (uz * c1 + vz * s1) * ro).setColor(r, g, b, aOut);
			vc.addVertex(p, cx + (ux * c1 + vx * s1) * ri, cy + (uy * c1 + vy * s1) * ri, cz + (uz * c1 + vz * s1) * ri).setColor(r, g, b, aIn);
		}
	}

	/** A small square across the direction x, y, z, {@code size} radians from its middle to an edge, {@code d} away. */
	private static void billboard(PoseStack.Pose p, VertexConsumer vc, float x, float y, float z, float size, float d, float r, float g,
			float b, float a) {
		// two directions across the ray
		float ux, uy, uz;
		if (Math.abs(y) < 0.9f) {
			ux = -z;
			uy = 0;
			uz = x;
		} else {
			ux = 0;
			uy = z;
			uz = -y;
		}
		float ul = Mth.sqrt(ux * ux + uy * uy + uz * uz);
		ux /= ul;
		uy /= ul;
		uz /= ul;
		float vx = y * uz - z * uy, vy = z * ux - x * uz, vz = x * uy - y * ux;
		float s = size * d;
		float cx = x * d, cy = y * d, cz = z * d;
		vc.addVertex(p, cx - ux * s - vx * s, cy - uy * s - vy * s, cz - uz * s - vz * s).setColor(r, g, b, a);
		vc.addVertex(p, cx + ux * s - vx * s, cy + uy * s - vy * s, cz + uz * s - vz * s).setColor(r, g, b, a);
		vc.addVertex(p, cx + ux * s + vx * s, cy + uy * s + vy * s, cz + uz * s + vz * s).setColor(r, g, b, a);
		vc.addVertex(p, cx - ux * s + vx * s, cy - uy * s + vy * s, cz - uz * s + vz * s).setColor(r, g, b, a);
	}

	// ------------------------------------------------------------------ planets

	/**
	 * A pixel cube round {@code c} (from the eye), {@code half} its half side, {@code grid} × {@code grid} flat
	 * squares a face, the Overworld's colours ({@code home}) or the Moon's, each face lit as a whole like a
	 * block's. Only the faces turned to the eye.
	 */
	private static void cube(PoseStack.Pose p, VertexConsumer vc, Vec3 c, double half, float reach, boolean home, int grid, Vec3 moonEye) {
		if (Math.max(Math.abs(c.x), Math.max(Math.abs(c.y), Math.abs(c.z))) < half) {
			return;
		}
		double cell = 2 * half / grid;
		for (int f = 0; f < 6; f++) {
			org.joml.Vector3f n = ShipPhysics.Cube.n(f), u = ShipPhysics.Cube.u(f), v = ShipPhysics.Cube.v(f);
			double mx = c.x + n.x * half, my = c.y + n.y * half, mz = c.z + n.z * half;
			if (mx * n.x + my * n.y + mz * n.z >= 0) {
				continue;
			}
			double sun = n.x * SUN.x + n.y * SUN.y + n.z * SUN.z;
			float light = (float) (0.22 + 0.78 * Math.max(0, sun));
			float[] colours = colours(home, f, grid);
			for (int i = 0; i < grid; i++) {
				for (int j = 0; j < grid; j++) {
					int at = (i * grid + j) * 3;
					float r = colours[at] * light, g = colours[at + 1] * light, b = colours[at + 2] * light;
					double x0 = -half + i * cell, z0 = -half + j * cell;
					if (moonEye != null) {
						double hx = x0 + cell / 2, hz = z0 + cell / 2;
						if (MoonLod.hides(moonEye, mx + u.x * hx + v.x * hz, my + u.y * hx + v.y * hz, mz + u.z * hx + v.z * hz)) {
							continue;
						}
					}
					corner(p, vc, mx, my, mz, u, v, x0, z0, reach, r, g, b);
					corner(p, vc, mx, my, mz, u, v, x0, z0 + cell, reach, r, g, b);
					corner(p, vc, mx, my, mz, u, v, x0 + cell, z0 + cell, reach, r, g, b);
					corner(p, vc, mx, my, mz, u, v, x0 + cell, z0, reach, r, g, b);
				}
			}
		}
	}

	/** A corner of a face's square: the face's middle m plus x along u and z along v, pulled in to {@code reach}. */
	private static void corner(PoseStack.Pose p, VertexConsumer vc, double mx, double my, double mz, org.joml.Vector3f u, org.joml.Vector3f v,
			double x, double z, float reach, float r, float g, float b) {
		double px = mx + u.x * x + v.x * z, py = my + u.y * x + v.y * z, pz = mz + u.z * x + v.z * z;
		double l = Math.sqrt(px * px + py * py + pz * pz);
		double k = l > reach ? reach / l : 1;
		vc.addVertex(p, (float) (px * k), (float) (py * k), (float) (pz * k)).setColor(r, g, b, 1f);
	}

	private static final java.util.Map<String, float[]> COLOURS = new java.util.HashMap<>();

	/** Face f's squares' colours, worked out once: by the way out of the cube's middle each square's middle is. */
	private static float[] colours(boolean home, int f, int grid) {
		return COLOURS.computeIfAbsent(home + ":" + f + ":" + grid, k -> {
			float[] out = new float[grid * grid * 3];
			org.joml.Vector3f n = ShipPhysics.Cube.n(f), u = ShipPhysics.Cube.u(f), v = ShipPhysics.Cube.v(f);
			for (int i = 0; i < grid; i++) {
				for (int j = 0; j < grid; j++) {
					double a = (i + 0.5) / grid * 2 - 1, b = (j + 0.5) / grid * 2 - 1;
					double x = n.x + u.x * a + v.x * b, y = n.y + u.y * a + v.y * b, z = n.z + u.z * a + v.z * b;
					double l = Math.sqrt(x * x + y * y + z * z);
					float[] col = home ? homeColour(x / l, y / l, z / l) : moonColour(x / l, y / l, z / l);
					// a little lighter or darker square by square, like a block's texture
					float jitter = (float) (1 + hash(f, i, j, home ? 21 : 22) * 0.06);
					for (int q = 0; q < 3; q++) {
						out[(i * grid + j) * 3 + q] = Mth.clamp(col[q] * jitter, 0, 1);
					}
				}
			}
			return out;
		});
	}

	// ------------------------------------------------------------------ colours

	/** Seas, land, sand and ice at the poles, in Minecraft's colours. */
	private static float[] homeColour(double x, double y, double z) {
		double land = noise(x * 3, y * 3, z * 3, 1) * 0.65 + noise(x * 7, y * 7, z * 7, 2) * 0.25 + noise(x * 17, y * 17, z * 17, 3) * 0.1;
		if (Math.abs(y) > 0.8 + noise(x * 6, y * 6, z * 6, 6) * 0.08) {
			// ice: pale, a little bluer where it is sea ice
			return land < 0.02 ? new float[] { 0.62f, 0.86f, 0.9f } : new float[] { 0.82f, 0.95f, 0.97f };
		}
		if (land < 0.02) {
			float deep = (float) Mth.clamp(-land * 2.5, 0, 1);
			return new float[] { Mth.lerp(deep, 0.16f, 0.07f), Mth.lerp(deep, 0.5f, 0.36f), Mth.lerp(deep, 0.92f, 0.82f) };
		}
		if (land < 0.05) {
			return new float[] { 0.86f, 0.82f, 0.58f };
		}
		float dry = (float) Mth.clamp(noise(x * 4 + 3, y * 4, z * 4, 7) + 0.1, 0, 1);
		return new float[] { Mth.lerp(dry, 0.1f, 0.45f), Mth.lerp(dry, 0.58f, 0.6f), Mth.lerp(dry, 0.12f, 0.2f) };
	}

	/** Grey, with darker seas of basalt and pale calcite. */
	private static float[] moonColour(double x, double y, double z) {
		double n = noise(x * 2.5, y * 2.5, z * 2.5, 11) * 0.7 + noise(x * 8, y * 8, z * 8, 12) * 0.3;
		float k = (float) Mth.clamp(0.5 + n * 0.9, 0, 1);
		float grey = Mth.lerp(k, 0.33f, 0.74f);
		return new float[] { grey, grey * 0.99f, grey * 1.02f };
	}

	/** Smooth value noise in 3D, about −1..1. */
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
