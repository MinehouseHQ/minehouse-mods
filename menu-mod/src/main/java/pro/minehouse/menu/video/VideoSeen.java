package pro.minehouse.menu.video;

import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

import net.fabricmc.loader.api.FabricLoader;

import pro.minehouse.menu.MinehouseMenu;

/**
 * Which version of each server video this player has already seen, in
 * config/minehouse-videos/seen.properties ({@code id=version}). Kept on the client as well as on
 * the server, so a video the server offers on its own ({@code "auto":true}, the trailer on the first
 * wardrobe) is not shown again even if the server lost track (Тимур, 01.12: «у всех по сто раз
 * проигрывается трейлер»). It outlives a reconnect and a mod update; a new version on the site
 * is a different value and plays once again.
 */
final class VideoSeen {
	private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("minehouse-videos").resolve("seen.properties");
	private static Properties cache;

	private VideoSeen() {
	}

	static synchronized boolean has(String id, String version) {
		return version != null && version.equals(load().getProperty(id));
	}

	static synchronized void put(String id, String version) {
		if (version == null || version.equals(load().getProperty(id))) {
			return;
		}
		cache.setProperty(id, version);
		try {
			Files.createDirectories(FILE.getParent());
			try (Writer out = Files.newBufferedWriter(FILE)) {
				cache.store(out, "MineHouse: videos already seen (id=version)");
			}
		} catch (Exception e) {
			MinehouseMenu.LOG.warn("Can't save {}: {}", FILE, e.toString());
		}
	}

	private static Properties load() {
		if (cache == null) {
			cache = new Properties();
			if (Files.isRegularFile(FILE)) {
				try (Reader in = Files.newBufferedReader(FILE)) {
					cache.load(in);
				} catch (Exception e) {
					MinehouseMenu.LOG.warn("Can't read {}: {}", FILE, e.toString());
				}
			}
		}
		return cache;
	}
}
