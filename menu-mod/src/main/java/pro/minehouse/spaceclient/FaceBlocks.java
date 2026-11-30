package pro.minehouse.spaceclient;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.joml.Quaternionf;
import org.joml.Vector3f;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Blocks standing on a planet's side (Timur 30.11: «мобы боком стоят, и блоки тоже, а должны
 * поворачиваться»). A planet's faces are the block grid turned by quarter turns ({@link ShipPhysics.Cube}),
 * so a block on a side keeps its state in that face's frame: a campfire, a torch, a slab, a lantern stand
 * on the side's ground as they would at home. Its shape (what you bump into and the outline), its model,
 * where it goes when placed and what holds it up are all that face's, turned into the world here. The top
 * face is plain vanilla. Must stay the same as the other copy (space-mod {@code pro.minehouse.space},
 * menu-mod {@code pro.minehouse.spaceclient}).
 */
public final class FaceBlocks {
	private static final Quaternionf[] ROT = new Quaternionf[6];
	/** Shapes turned onto faces 1-5, by shape (shapes are shared, so this stays small). */
	private static final Map<VoxelShape, VoxelShape[]> SHAPES = new ConcurrentHashMap<>();

	static {
		for (int f = 0; f < 6; f++) {
			ROT[f] = ShipPhysics.Cube.toCube(f);
		}
	}

	private FaceBlocks() {
	}

	private static final net.minecraft.resources.ResourceKey<Level> SPACE = net.minecraft.resources.ResourceKey.create(
			net.minecraft.core.registries.Registries.DIMENSION, net.minecraft.resources.Identifier.fromNamespaceAndPath("minehouse-space", "space"));

	/** The side (1-5) the block at {@code pos} stands on, or 0: the top face, or not by a planet, or not in space. */
	public static int face(Level level, BlockPos pos) {
		if (!SPACE.equals(level.dimension())) {
			return 0;
		}
		return faceInSpace(pos);
	}

	private static int faceInSpace(BlockPos pos) {
		double x = pos.getX() + 0.5, y = pos.getY() + 0.5, z = pos.getZ() + 0.5;
		for (ShipPhysics.Planets.Body b : ShipPhysics.Planets.ALL) {
			double dx = x - b.x(), dy = y - b.y(), dz = z - b.z();
			if (Math.max(Math.abs(dx), Math.max(Math.abs(dy), Math.abs(dz))) - b.half() < b.reach()) {
				int f = ShipPhysics.Cube.faceOut(dx, dy, dz);
				return f >= 1 && f <= 5 ? f : 0;
			}
		}
		return 0;
	}

	/** {@link #face(Level, BlockPos)} for whatever a shape is asked of: a level or one of its chunks; 0 for anything else. */
	public static int face(BlockGetter getter, BlockPos pos) {
		Level level = getter instanceof Level l ? l : getter instanceof LevelChunk c ? c.getLevel() : null;
		return level == null ? 0 : face(level, pos);
	}

	public static Quaternionf rotation(int f) {
		return new Quaternionf(ROT[f]);
	}

	/** A direction of face f's frame in the world ({@code toWorld}), or back. */
	public static Direction turn(int f, Direction d, boolean toWorld) {
		Quaternionf q = rotation(f);
		if (!toWorld) {
			q.conjugate();
		}
		Vector3f v = q.transform(new Vector3f(d.getStepX(), d.getStepY(), d.getStepZ()));
		return Direction.getApproximateNearest(v.x, v.y, v.z);
	}

	/** A cell {@code p} seen from the block at {@code c} in face f's frame, in the world ({@code toWorld}), or back. */
	public static BlockPos turn(int f, BlockPos c, BlockPos p, boolean toWorld) {
		Quaternionf q = rotation(f);
		if (!toWorld) {
			q.conjugate();
		}
		Vector3f v = q.transform(new Vector3f(p.getX() - c.getX(), p.getY() - c.getY(), p.getZ() - c.getZ()));
		return c.offset(Math.round(v.x), Math.round(v.y), Math.round(v.z));
	}

	/** A point in a block ({@code 0-1}) of face f's frame, in the world's: turned about the block's middle. */
	public static Vector3f turnInBlock(int f, float x, float y, float z) {
		Vector3f v = ROT[f].transform(new Vector3f(x - 0.5f, y - 0.5f, z - 0.5f), new Vector3f());
		return v.add(0.5f, 0.5f, 0.5f);
	}

	/** A block's shape in face f's frame, as it lies in the world. */
	public static VoxelShape turn(int f, VoxelShape s) {
		if (f <= 0 || s.isEmpty() || s == Shapes.block()) {
			return s;
		}
		VoxelShape[] turned = SHAPES.computeIfAbsent(s, k -> new VoxelShape[6]);
		VoxelShape t = turned[f];
		if (t == null) {
			List<AABB> boxes = new ArrayList<>(s.toAabbs());
			VoxelShape out = Shapes.empty();
			for (AABB b : boxes) {
				Vector3f a = turnInBlock(f, (float) b.minX, (float) b.minY, (float) b.minZ);
				Vector3f z = turnInBlock(f, (float) b.maxX, (float) b.maxY, (float) b.maxZ);
				out = Shapes.or(out, Shapes.box(snap(Math.min(a.x, z.x)), snap(Math.min(a.y, z.y)), snap(Math.min(a.z, z.z)),
						snap(Math.max(a.x, z.x)), snap(Math.max(a.y, z.y)), snap(Math.max(a.z, z.z))));
			}
			t = turned[f] = out.optimize();
		}
		return t;
	}

	/** Back onto the 1/16 grid the turn's float maths may have nudged off. */
	private static double snap(float v) {
		double s = Math.round(v * 16.0) / 16.0;
		return Math.abs(s - v) < 1.0e-4 ? s : v;
	}

	/**
	 * {@code level} as the block at {@code c} on face f sees it: in the face's frame, so what it asks of the
	 * cell below it is the cell under it on the face. Every cell it is asked about is turned into the world
	 * and asked of the level itself. (So, once it is asked through such a view, a block is not turned again:
	 * the view is not a level.)
	 */
	@SuppressWarnings("unchecked")
	public static <T> T view(Class<T> type, T level, int f, BlockPos c) {
		InvocationHandler h = (proxy, method, args) -> {
			if (method.getDeclaringClass() == Object.class) {
				return switch (method.getName()) {
					case "hashCode" -> System.identityHashCode(proxy);
					case "equals" -> proxy == args[0];
					default -> "FaceBlocks view of " + level;
				};
			}
			if (args != null) {
				args = args.clone();
				for (int i = 0; i < args.length; i++) {
					if (args[i] instanceof BlockPos p) {
						args[i] = turn(f, c, p, true);
					}
				}
			}
			try {
				return method.invoke(level, args);
			} catch (java.lang.reflect.InvocationTargetException e) {
				throw e.getCause();
			}
		};
		return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] { type }, h);
	}
}
