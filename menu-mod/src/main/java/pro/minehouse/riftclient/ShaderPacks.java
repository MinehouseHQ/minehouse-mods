package pro.minehouse.riftclient;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Enumeration;
import java.util.Properties;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import net.fabricmc.loader.api.FabricLoader;

/**
 * Whether an Iris shader pack is drawing the world (Complementary, BSL and the like). Such a pack
 * replaces the game's shaders: core shaders from resource packs are not used, and every render type
 * is drawn by one of the pack's programs (gbuffers_*), lit and fogged its own way. Asked of Iris's
 * public API by reflection, so this mod needs no Iris to build or run; checked again every 2 s,
 * since the pack can be switched on and off in game.
 */
public final class ShaderPacks {
	private static Boolean inUse;
	private static long checkedAt;

	private ShaderPacks() {
	}

	public static boolean inUse() {
		long now = System.nanoTime();
		if (inUse != null && now - checkedAt < 2_000_000_000L) {
			return inUse;
		}
		checkedAt = now;
		boolean on = false;
		if (FabricLoader.getInstance().isModLoaded("iris")) {
			try {
				Class<?> api = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
				Object instance = api.getMethod("getInstance").invoke(null);
				on = (Boolean) api.getMethod("isShaderPackInUse").invoke(instance);
			} catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
				on = true; // an Iris we don't know: assume a pack is on
			}
		}
		inUse = on;
		return on;
	}

	private static String scannedPack;
	private static String scannedProgram;
	private static Boolean scanned;
	private static long readAt;

	/**
	 * Whether the selected pack has a program of its own, such as gbuffers_spidereyes: without one Iris
	 * falls back to another (eyes to the deferred textured program), which can draw things quite unlike
	 * their own. Read from config/iris.properties and the pack's zip or folder in shaderpacks/, once per
	 * pack; null when that can't be told.
	 */
	public static Boolean hasProgram(String name) {
		long now = System.nanoTime();
		if (scannedPack != null && name.equals(scannedProgram) && now - readAt < 2_000_000_000L) {
			return scanned;
		}
		readAt = now;
		Path game = FabricLoader.getInstance().getGameDir();
		String pack = null;
		try (Reader in = Files.newBufferedReader(game.resolve("config/iris.properties"), StandardCharsets.UTF_8)) {
			Properties p = new Properties();
			p.load(in);
			pack = p.getProperty("shaderPack");
		} catch (IOException | RuntimeException e) {
			return null;
		}
		if (pack == null || pack.isBlank()) {
			return null;
		}
		if (pack.equals(scannedPack) && name.equals(scannedProgram)) {
			return scanned;
		}
		scannedPack = pack;
		scannedProgram = name;
		scanned = scan(game.resolve("shaderpacks").resolve(pack), "/" + name + ".fsh");
		return scanned;
	}

	private static Boolean scan(Path pack, String suffix) {
		try {
			if (Files.isDirectory(pack)) {
				try (Stream<Path> files = Files.walk(pack, 8)) {
					return files.anyMatch(f -> ("/" + f.getFileName()).endsWith(suffix) && f.toString().contains("shaders"));
				}
			}
			if (Files.isRegularFile(pack)) {
				try (ZipFile zip = new ZipFile(pack.toFile())) {
					for (Enumeration<? extends ZipEntry> e = zip.entries(); e.hasMoreElements();) {
						String entry = "/" + e.nextElement().getName();
						if (entry.endsWith(suffix) && entry.contains("/shaders/")) {
							return true;
						}
					}
					return false;
				}
			}
		} catch (IOException | RuntimeException e) {
			return null;
		}
		return null;
	}
}
