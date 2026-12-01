package pro.minehouse.spaceclient;

import java.io.InputStream;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Locale;

/**
 * Box3D (Erin Catto's 3D physics engine, MIT) through Java's FFM API: the library mhbox3d from
 * mods/box3d-native (Box3D with a small C face, mh_box3d.c), built for each platform by CI and shipped in
 * the jar under natives/&lt;os&gt;-&lt;arch&gt;/. Must stay the same as pro.minehouse.space.Box3D in the
 * Space mod (mods/space-mod).
 *
 * <p>{@link #available()} is false where there is no library for the platform or it would not load: ships then
 * fly by {@link ShipPhysics}' own simple steps, as before Box3D.
 */
public final class Box3D {
	/** The C face's version this class calls (mh_version). */
	private static final int VERSION = 1;
	private static final ValueLayout.OfInt I = ValueLayout.JAVA_INT;
	private static final ValueLayout.OfLong L = ValueLayout.JAVA_LONG;
	private static final ValueLayout.OfFloat F = ValueLayout.JAVA_FLOAT;
	private static final ValueLayout.OfDouble D = ValueLayout.JAVA_DOUBLE;

	private static final boolean OK;
	private static final String WHY;
	private static MethodHandle worldCreate, worldDestroy, worldStep, bodyCreate, bodyDestroy, bodyAddBox, shapeDestroy, bodyUpdateMass,
			bodyMass, bodyGet, bodySetTransform, bodySetVelocity, bodyApplyForce, bodySetDamping, bodySetBullet, bodyTouching;

	static {
		boolean ok = false;
		String why = null;
		try {
			ok = load();
		} catch (Throwable t) {
			why = t.toString();
		}
		OK = ok;
		WHY = ok ? null : why == null ? "no library for " + platform() : why;
	}

	private Box3D() {
	}

	/** Whether Box3D is loaded here. */
	public static boolean available() {
		return OK;
	}

	/** Why it is not (for the log), or null. */
	public static String whyNot() {
		return WHY;
	}

	/** natives/ folder name of this platform, as box3d-native.yml names them. */
	static String platform() {
		String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
		String arch = System.getProperty("os.arch", "").toLowerCase(Locale.ROOT);
		String a = arch.equals("amd64") || arch.equals("x86_64") ? "x86_64" : arch.equals("aarch64") || arch.equals("arm64") ? "aarch64" : arch;
		String o = os.startsWith("windows") ? "windows" : os.startsWith("mac") || os.startsWith("darwin") ? "macos" : "linux";
		return o + "-" + a;
	}

	private static boolean load() throws Throwable {
		String p = platform();
		String file = p.startsWith("windows") ? "mhbox3d.dll" : p.startsWith("macos") ? "libmhbox3d.dylib" : "libmhbox3d.so";
		Path lib;
		String override = System.getProperty("minehouse.box3d");
		if (override != null) {
			lib = Path.of(override);
		} else {
			try (InputStream in = Box3D.class.getResourceAsStream("/natives/" + p + "/" + file)) {
				if (in == null) {
					return false;
				}
				Path dir = Files.createTempDirectory("minehouse-box3d");
				lib = dir.resolve(file);
				Files.copy(in, lib, StandardCopyOption.REPLACE_EXISTING);
				lib.toFile().deleteOnExit();
				dir.toFile().deleteOnExit();
			}
		}
		Linker linker = Linker.nativeLinker();
		SymbolLookup lookup = SymbolLookup.libraryLookup(lib, Arena.global());
		MethodHandle version = h(linker, lookup, "mh_version", FunctionDescriptor.of(I));
		int v = (int) version.invokeExact();
		if (v != VERSION) {
			throw new IllegalStateException("mhbox3d version " + v + ", want " + VERSION);
		}
		worldCreate = h(linker, lookup, "mh_world_create", FunctionDescriptor.of(I));
		worldDestroy = h(linker, lookup, "mh_world_destroy", FunctionDescriptor.ofVoid(I));
		worldStep = h(linker, lookup, "mh_world_step", FunctionDescriptor.ofVoid(I, F, I));
		bodyCreate = h(linker, lookup, "mh_body_create", FunctionDescriptor.of(L, I, I, D, D, D, F, F, F, F));
		bodyDestroy = h(linker, lookup, "mh_body_destroy", FunctionDescriptor.ofVoid(L));
		bodyAddBox = h(linker, lookup, "mh_body_add_box", FunctionDescriptor.of(L, L, F, F, F, F, F, F, F, F, F, I));
		shapeDestroy = h(linker, lookup, "mh_shape_destroy", FunctionDescriptor.ofVoid(L, I));
		bodyUpdateMass = h(linker, lookup, "mh_body_update_mass", FunctionDescriptor.ofVoid(L));
		bodyMass = h(linker, lookup, "mh_body_mass", FunctionDescriptor.of(F, L));
		bodyGet = h(linker, lookup, "mh_body_get", FunctionDescriptor.ofVoid(L, ValueLayout.ADDRESS));
		bodySetTransform = h(linker, lookup, "mh_body_set_transform", FunctionDescriptor.ofVoid(L, D, D, D, F, F, F, F));
		bodySetVelocity = h(linker, lookup, "mh_body_set_velocity", FunctionDescriptor.ofVoid(L, F, F, F, F, F, F));
		bodyApplyForce = h(linker, lookup, "mh_body_apply_force", FunctionDescriptor.ofVoid(L, F, F, F));
		bodySetDamping = h(linker, lookup, "mh_body_set_damping", FunctionDescriptor.ofVoid(L, F, F));
		bodySetBullet = h(linker, lookup, "mh_body_set_bullet", FunctionDescriptor.ofVoid(L, I));
		bodyTouching = h(linker, lookup, "mh_body_touching", FunctionDescriptor.of(I, L, F, F, F, F));
		return true;
	}

	private static MethodHandle h(Linker linker, SymbolLookup lookup, String name, FunctionDescriptor fd) {
		return linker.downcallHandle(lookup.find(name).orElseThrow(() -> new IllegalStateException("no " + name)), fd);
	}

	private static RuntimeException rethrow(Throwable t) {
		return t instanceof RuntimeException r ? r : new IllegalStateException(t);
	}

	// ------------------------------------------------------------------ calls (only when available())

	public static int worldCreate() {
		try {
			return (int) worldCreate.invokeExact();
		} catch (Throwable t) {
			throw rethrow(t);
		}
	}

	public static void worldDestroy(int world) {
		try {
			worldDestroy.invokeExact(world);
		} catch (Throwable t) {
			throw rethrow(t);
		}
	}

	public static void worldStep(int world, float dt, int subSteps) {
		try {
			worldStep.invokeExact(world, dt, subSteps);
		} catch (Throwable t) {
			throw rethrow(t);
		}
	}

	/** type: 0 static, 1 kinematic, 2 dynamic. */
	public static long bodyCreate(int world, int type, double x, double y, double z, float qx, float qy, float qz, float qw) {
		try {
			return (long) bodyCreate.invokeExact(world, type, x, y, z, qx, qy, qz, qw);
		} catch (Throwable t) {
			throw rethrow(t);
		}
	}

	public static void bodyDestroy(long body) {
		try {
			bodyDestroy.invokeExact(body);
		} catch (Throwable t) {
			throw rethrow(t);
		}
	}

	public static long bodyAddBox(long body, float hx, float hy, float hz, float cx, float cy, float cz, float density, float friction,
			float restitution, boolean updateMass) {
		try {
			return (long) bodyAddBox.invokeExact(body, hx, hy, hz, cx, cy, cz, density, friction, restitution, updateMass ? 1 : 0);
		} catch (Throwable t) {
			throw rethrow(t);
		}
	}

	public static void shapeDestroy(long shape, boolean updateMass) {
		try {
			shapeDestroy.invokeExact(shape, updateMass ? 1 : 0);
		} catch (Throwable t) {
			throw rethrow(t);
		}
	}

	public static void bodyUpdateMass(long body) {
		try {
			bodyUpdateMass.invokeExact(body);
		} catch (Throwable t) {
			throw rethrow(t);
		}
	}

	public static float bodyMass(long body) {
		try {
			return (float) bodyMass.invokeExact(body);
		} catch (Throwable t) {
			throw rethrow(t);
		}
	}

	/** out: position (3), rotation x y z w (4), linear velocity (3, a second), angular velocity (3, radians a second, world). */
	public static void bodyGet(long body, double[] out) {
		try (Arena arena = Arena.ofConfined()) {
			MemorySegment seg = arena.allocate(D, 13);
			bodyGet.invokeExact(body, seg);
			MemorySegment.copy(seg, D, 0, out, 0, 13);
		} catch (Throwable t) {
			throw rethrow(t);
		}
	}

	public static void bodySetTransform(long body, double x, double y, double z, float qx, float qy, float qz, float qw) {
		try {
			bodySetTransform.invokeExact(body, x, y, z, qx, qy, qz, qw);
		} catch (Throwable t) {
			throw rethrow(t);
		}
	}

	public static void bodySetVelocity(long body, float vx, float vy, float vz, float wx, float wy, float wz) {
		try {
			bodySetVelocity.invokeExact(body, vx, vy, vz, wx, wy, wz);
		} catch (Throwable t) {
			throw rethrow(t);
		}
	}

	public static void bodyApplyForce(long body, float fx, float fy, float fz) {
		try {
			bodyApplyForce.invokeExact(body, fx, fy, fz);
		} catch (Throwable t) {
			throw rethrow(t);
		}
	}

	public static void bodySetDamping(long body, float linear, float angular) {
		try {
			bodySetDamping.invokeExact(body, linear, angular);
		} catch (Throwable t) {
			throw rethrow(t);
		}
	}

	public static void bodySetBullet(long body, boolean bullet) {
		try {
			bodySetBullet.invokeExact(body, bullet ? 1 : 0);
		} catch (Throwable t) {
			throw rethrow(t);
		}
	}

	/** How many of the body's contacts push it along (ux, uy, uz) by at least minDot: with "up", whether it stands on something. */
	public static int bodyTouching(long body, float ux, float uy, float uz, float minDot) {
		try {
			return (int) bodyTouching.invokeExact(body, ux, uy, uz, minDot);
		} catch (Throwable t) {
			throw rethrow(t);
		}
	}
}
