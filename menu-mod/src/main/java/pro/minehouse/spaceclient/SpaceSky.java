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
 * lit balls. In space the balls hang where the server has them ({@link #HOME}, {@link #MOON} must match
 * Space.HOME and Space.MOON_BALL): fly into one and the server takes the ship down into its world. From the
 * Moon the Overworld hangs big in the black sky.
 *
 * <p>Drawn like the End opening's beam (riftclient.LimboBeams): debug quads, nothing written to depth, and
 * every vertex further than {@link #reach} pulled in along its ray to that distance, so a ball thousands of
 * blocks off sits on the screen where it really is and anything nearer (a ship, the ground) hides it. Only
 * the half of a ball that faces the eye is drawn.
 */
public final class SpaceSky {
	/** Middle and radius of the Overworld's ball in space. */
	static final Vec3 HOME = new Vec3(0, -2600, 0);
	static final double HOME_R = 2400;
	static final Vec3 MOON = new Vec3(700, 60, -1100);
	static final double MOON_R = 160;
	/** Where the light comes from, the same in space and on the Moon. */
	static final Vec3 SUN = new Vec3(-0.55, 0.42, 0.72).normalize();
	/** Seen from the Moon: where the Overworld hangs, and how wide (radians across its radius). */
	static final Vec3 HOME_FROM_MOON = new Vec3(0.35, 0.42, -0.84).normalize();
	static final double HOME_FROM_MOON_ANGLE = 0.2;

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

	static boolean onMoon(Minecraft mc) {
		return mc.level != null && "minehouse-space:moon".equals(mc.level.dimension().identifier().toString());
	}

	/** Far things are drawn at most this far: behind nearly all the ground in view, in front of the far plane. */
	private static float reach(Minecraft mc) {
		return Math.max(64, Math.min(mc.options.getEffectiveRenderDistance() * 16 * 0.9f, 600));
	}

	static void submit(LevelRenderContext ctx) {
		Minecraft mc = Minecraft.getInstance();
		boolean space = inSpace(mc), moon = onMoon(mc);
		if (!space && !moon) {
			return;
		}
		Vec3 cam = mc.gameRenderer.mainCamera().position();
		float reach = reach(mc);
		PoseStack pose = ctx.poseStack();
		ctx.submitNodeCollector().submitCustomGeometry(pose, RenderTypes.debugQuads(), (p, vc) -> {
			stars(p, vc, reach);
			sun(p, vc, reach);
			if (space) {
				ball(p, vc, HOME.subtract(cam), HOME_R, reach, true, 96, 48);
				ball(p, vc, MOON.subtract(cam), MOON_R, reach, false, 48, 24);
			} else {
				// No parallax from the Moon's ground: the Overworld is a far thing in its sky.
				double d = 4000;
				ball(p, vc, HOME_FROM_MOON.scale(d), d * Math.sin(HOME_FROM_MOON_ANGLE), reach, true, 64, 32);
			}
		});
	}

	// ------------------------------------------------------------------ stars and the sun

	private static void stars(PoseStack.Pose p, VertexConsumer vc, float reach) {
		float d = reach * 0.98f;
		for (int i = 0; i < STARS; i++) {
			int o = i * 6;
			float b = STAR[o + 4], warm = STAR[o + 5];
			float r = b * (0.85f + 0.15f * Math.max(0, warm)), g = b * 0.9f, bl = b * (0.85f + 0.15f * Math.max(0, -warm));
			billboard(p, vc, STAR[o], STAR[o + 1], STAR[o + 2], STAR[o + 3], d, r, g, bl, 1f);
		}
	}

	private static void sun(PoseStack.Pose p, VertexConsumer vc, float reach) {
		float d = reach * 0.97f;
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
	 * A lit ball round {@code c} (from the eye) of radius {@code radius}, {@code lon} × {@code lat} quads, the
	 * Overworld's colours ({@code home}) or the Moon's. Only quads facing the eye; then the Overworld's haze.
	 */
	private static void ball(PoseStack.Pose p, VertexConsumer vc, Vec3 c, double radius, float reach, boolean home, int lon, int lat) {
		double dist = c.length();
		if (dist < radius) {
			return;
		}
		float[] colours = colours(home, lon, lat);
		float[][] row = null;
		for (int j = 0; j <= lat; j++) {
			double phi = Math.PI * j / lat - Math.PI / 2;
			float[][] next = new float[lon + 1][];
			for (int i = 0; i <= lon; i++) {
				double theta = 2 * Math.PI * i / lon;
				double nx = Math.cos(phi) * Math.cos(theta), ny = Math.sin(phi), nz = Math.cos(phi) * Math.sin(theta);
				next[i] = point(c, radius, nx, ny, nz, reach, colours, (j * (lon + 1) + i) * 3);
			}
			if (row != null) {
				for (int i = 0; i < lon; i++) {
					quad(p, vc, row[i], row[i + 1], next[i + 1], next[i]);
				}
			}
			row = next;
		}
		if (home) {
			haze(p, vc, c, radius, reach, lon, lat);
		}
	}

	/** x, y, z (pulled in), r, g, b, a, and whether it faces the eye (1) or not (0). */
	private static float[] point(Vec3 c, double radius, double nx, double ny, double nz, float reach, float[] colours, int at) {
		double x = c.x + nx * radius, y = c.y + ny * radius, z = c.z + nz * radius;
		double l = Math.sqrt(x * x + y * y + z * z);
		boolean facing = nx * x + ny * y + nz * z < 0;
		double k = l > reach ? reach / l : 1;
		double sun = nx * SUN.x + ny * SUN.y + nz * SUN.z;
		double light = 0.05 + 0.95 * Math.max(0, sun);
		return new float[] { (float) (x * k), (float) (y * k), (float) (z * k), (float) (colours[at] * light), (float) (colours[at + 1] * light),
				(float) (colours[at + 2] * light), 1f, facing ? 1 : 0 };
	}

	private static final java.util.Map<String, float[]> COLOURS = new java.util.HashMap<>();

	/** The ball's colours at every point of its grid, worked out once. */
	private static float[] colours(boolean home, int lon, int lat) {
		return COLOURS.computeIfAbsent(home + ":" + lon + "x" + lat, k -> {
			float[] out = new float[(lat + 1) * (lon + 1) * 3];
			for (int j = 0; j <= lat; j++) {
				double phi = Math.PI * j / lat - Math.PI / 2;
				for (int i = 0; i <= lon; i++) {
					double theta = 2 * Math.PI * i / lon;
					double nx = Math.cos(phi) * Math.cos(theta), ny = Math.sin(phi), nz = Math.cos(phi) * Math.sin(theta);
					float[] col = home ? homeColour(nx, ny, nz) : moonColour(nx, ny, nz);
					System.arraycopy(col, 0, out, (j * (lon + 1) + i) * 3, 3);
				}
			}
			return out;
		});
	}

	private static void quad(PoseStack.Pose p, VertexConsumer vc, float[] a, float[] b, float[] c, float[] d) {
		if (a[7] + b[7] + c[7] + d[7] == 0) {
			return;
		}
		for (float[] v : new float[][] { a, b, c, d }) {
			vc.addVertex(p, v[0], v[1], v[2]).setColor(v[3], v[4], v[5], v[6]);
		}
	}

	/** The Overworld's blue haze: a shell a little bigger, clear facing the eye, thick at the edge, lit by the sun. */
	private static void haze(PoseStack.Pose p, VertexConsumer vc, Vec3 c, double radius, float reach, int lon, int lat) {
		double r = radius * 1.03;
		double dist = c.length();
		float[][] row = null;
		for (int j = 0; j <= lat; j++) {
			double phi = Math.PI * j / lat - Math.PI / 2;
			float[][] next = new float[lon + 1][];
			for (int i = 0; i <= lon; i++) {
				double theta = 2 * Math.PI * i / lon;
				double nx = Math.cos(phi) * Math.cos(theta), ny = Math.sin(phi), nz = Math.cos(phi) * Math.sin(theta);
				double x = c.x + nx * r, y = c.y + ny * r, z = c.z + nz * r;
				double l = Math.sqrt(x * x + y * y + z * z);
				double toEye = -(nx * x + ny * y + nz * z) / l;
				double k = l > reach ? reach / l : 1;
				double sun = nx * SUN.x + ny * SUN.y + nz * SUN.z;
				double light = Mth.clamp(sun * 1.4 + 0.25, 0, 1);
				double edge = Math.pow(1 - Math.max(0, Math.min(1, toEye)), 3);
				float a = (float) (Math.min(0.85, 0.05 + edge * 1.1) * light);
				next[i] = new float[] { (float) (x * k), (float) (y * k), (float) (z * k), 0.45f, 0.68f, 1f, a, toEye > 0 && dist > r ? 1 : 0 };
			}
			if (row != null) {
				for (int i = 0; i < lon; i++) {
					quad(p, vc, row[i], row[i + 1], next[i + 1], next[i]);
				}
			}
			row = next;
		}
	}

	// ------------------------------------------------------------------ colours

	/** Seas, land, sand, snow at the poles, and some cloud. */
	private static float[] homeColour(double x, double y, double z) {
		double land = noise(x * 3, y * 3, z * 3, 1) * 0.65 + noise(x * 7, y * 7, z * 7, 2) * 0.25 + noise(x * 17, y * 17, z * 17, 3) * 0.1;
		double cloud = noise(x * 5 + 9, y * 9, z * 5, 4) * 0.6 + noise(x * 13, y * 13, z * 13, 5) * 0.4;
		float r, g, b;
		if (Math.abs(y) > 0.86 + noise(x * 9, y * 9, z * 9, 6) * 0.06) {
			r = 0.92f;
			g = 0.95f;
			b = 0.98f;
		} else if (land < 0.02) {
			float deep = (float) Mth.clamp(-land * 2.5, 0, 1);
			r = Mth.lerp(deep, 0.18f, 0.08f);
			g = Mth.lerp(deep, 0.42f, 0.22f);
			b = Mth.lerp(deep, 0.72f, 0.52f);
		} else if (land < 0.06) {
			r = 0.82f;
			g = 0.77f;
			b = 0.55f;
		} else {
			float dry = (float) Mth.clamp(noise(x * 4 + 3, y * 4, z * 4, 7) + 0.1, 0, 1);
			r = Mth.lerp(dry, 0.28f, 0.55f);
			g = Mth.lerp(dry, 0.55f, 0.52f);
			b = Mth.lerp(dry, 0.2f, 0.28f);
		}
		float white = (float) Mth.clamp((cloud - 0.18) * 2.2, 0, 0.85);
		return new float[] { Mth.lerp(white, r, 1f), Mth.lerp(white, g, 1f), Mth.lerp(white, b, 1f) };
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
