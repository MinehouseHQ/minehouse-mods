package pro.minehouse.boot;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.stream.Stream;
import net.fabricmc.api.EnvType;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.fabricmc.loader.api.Version;
import net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint;
import net.fabricmc.loader.impl.launch.FabricLauncherBase;
import net.fabricmc.loader.impl.metadata.LoaderModMetadata;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.FabricUtil;
import org.spongepowered.asm.mixin.Mixins;
import org.spongepowered.asm.mixin.extensibility.IMixinConfig;
import org.spongepowered.asm.mixin.transformer.Config;

/**
 * The MineHouse loader: the small jar that sits in mods/ as minehouse-client.jar and keeps the
 * real mod up to date without restarting the game, the way Essential does on Fabric.
 *
 * Fabric loads every jar in mods/ before any mod code runs, so a mod can't swap its own jar for
 * a newer one in the same run. This jar hardly ever changes; the mod itself is a normal
 * minehouse-client jar kept in &lt;game&gt;/minehouse/client/. Before Minecraft starts (preLaunch)
 * the loader asks the site which version is current (/modpack/manifest.json, field `client`),
 * downloads it in a small window if it isn't there yet ({@link BootWindow}), and then plugs it
 * into this very run:
 * <ul>
 *   <li>the jar (and the jars nested in it) goes on Knot's classpath;</li>
 *   <li>its mixin configs are added to Mixin, which picks them up before the first Minecraft
 *   class it transforms;</li>
 *   <li>its files become this mod's files (ModContainer roots), so its assets and lang load;</li>
 *   <li>its preLaunch, main and client entrypoints are called from the loader's own.</li>
 * </ul>
 * No connection: the newest jar already in the folder is used. Nothing there and no connection:
 * the game starts without MineHouse this time.
 *
 * The mod finds out it runs this way from the system properties below and then updates only
 * this jar (rarely, after the game exits), see PackUpdater.
 */
public final class Boot implements PreLaunchEntrypoint {
	public static final Logger LOG = LoggerFactory.getLogger("MineHouse Loader");

	static final String ID = "minehouse-client";
	/** The loader's own jar; set once the mod is loaded through it. */
	public static final String PROP_BOOT_JAR = "minehouse.boot.jar";
	/** The loaded mod's jar and version. */
	public static final String PROP_CLIENT_JAR = "minehouse.client.jar";
	public static final String PROP_CLIENT_VERSION = "minehouse.client.version";
	static final String DEFAULT_URL = "https://www.minehouse.pro/modpack/manifest.json";
	private static final String PREFIX = "minehouse-client-";

	/** The mod's entrypoints by key (main, client), run by {@link BootClient} and {@link BootMain}. */
	private static final Map<String, List<String>> ENTRYPOINTS = new java.util.HashMap<>();
	private static volatile boolean loaded;

	/** What the site says is current. */
	record Remote(String version, String url, String sha512, long size) {
	}

	@Override
	public void onPreLaunch() {
		if (loaded || System.getProperty(PROP_CLIENT_JAR) != null) {
			return;
		}
		Path jar;
		try {
			jar = pick();
		} catch (Throwable t) {
			LOG.warn("Can't check the MineHouse mod, using what is installed", t);
			jar = newestCached(dir());
		}
		if (jar == null) {
			LOG.warn("No MineHouse mod in {} and the site can't be reached: starting without it", dir());
			return;
		}
		// From here on a failure means a half-loaded mod: let the game report it like any mod crash.
		try {
			load(jar);
		} catch (RuntimeException e) {
			throw e;
		} catch (Exception e) {
			throw new RuntimeException("Can't load the MineHouse mod from " + jar, e);
		}
		runEntrypoints(jar, "preLaunch", PreLaunchEntrypoint.class, PreLaunchEntrypoint::onPreLaunch);
	}

	// ---- which jar --------------------------------------------------------------

	static Path dir() {
		return FabricLoader.getInstance().getGameDir().resolve("minehouse").resolve("client");
	}

	/** The jar to load: the site's current one (downloading it first), else the newest we have. */
	private static Path pick() throws Exception {
		Path dir = dir();
		Files.createDirectories(dir);
		Remote remote;
		try {
			remote = remote();
		} catch (Exception e) {
			LOG.warn("Can't reach the MineHouse site ({}), using the mod already installed", e.toString());
			return newestCached(dir);
		}
		if (remote == null) {
			return newestCached(dir);
		}
		Path target = dir.resolve(PREFIX + remote.version() + ".jar");
		if (Files.isRegularFile(target) && Files.size(target) == remote.size() && remote.sha512().equals(sha512(target))) {
			cleanup(dir, target);
			return target;
		}
		Path cached = newestCached(dir);
		Path got = download(remote, target, cached);
		if (got != null) {
			cleanup(dir, got);
			return got;
		}
		return cached;
	}

	/** The `client` entry of the site's manifest; null when the site has none for this Minecraft. */
	private static Remote remote() throws Exception {
		String url = updateUrl();
		if (url.isEmpty()) {
			return null;
		}
		HttpClient http = HttpClient.newBuilder()
			.version(HttpClient.Version.HTTP_1_1)
			.connectTimeout(Duration.ofSeconds(6))
			.followRedirects(HttpClient.Redirect.NORMAL)
			.build();
		HttpResponse<String> res = http.send(
			HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(8)).GET().build(),
			HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
		if (res.statusCode() != 200) {
			throw new IOException("manifest: HTTP " + res.statusCode());
		}
		return parseRemote(res.body(), minecraftVersion());
	}

	/** Pulled out for tests: the client entry, if it fits the running Minecraft. */
	static Remote parseRemote(String manifestJson, String runningMinecraft) {
		JsonObject m = JsonParser.parseString(manifestJson).getAsJsonObject();
		if (!m.has("client") || !m.get("client").isJsonObject()) {
			LOG.info("The site doesn't publish the mod for the loader yet");
			return null;
		}
		String site = m.has("minecraft") ? m.get("minecraft").getAsString() : "";
		if (!sameMinecraft(site, runningMinecraft)) {
			LOG.info("The site's MineHouse is for Minecraft {}, this is {}: not updating", site, runningMinecraft);
			return null;
		}
		JsonObject c = m.getAsJsonObject("client");
		String version = c.get("version").getAsString();
		if (!version.matches("[0-9A-Za-z.+_-]+")) {
			throw new IllegalArgumentException("bad client version in manifest: " + version);
		}
		return new Remote(version, c.get("url").getAsString(), c.get("sha512").getAsString(), c.get("size").getAsLong());
	}

	/** The site's Minecraft (e.g. 26.3) fits the running one (26.3 or 26.3.x); unknown fits anything. */
	static boolean sameMinecraft(String site, String running) {
		return site == null || site.isEmpty() || running.isEmpty() || running.equals(site) || running.startsWith(site + ".");
	}

	private static String minecraftVersion() {
		return FabricLoader.getInstance().getModContainer("minecraft")
			.map(c -> c.getMetadata().getVersion().getFriendlyString()).orElse("");
	}

	/** config/minehouse-menu.properties `update.url`, the same the mod reads. */
	private static String updateUrl() {
		Path file = FabricLoader.getInstance().getConfigDir().resolve("minehouse-menu.properties");
		if (Files.isRegularFile(file)) {
			Properties p = new Properties();
			try (InputStream in = Files.newInputStream(file)) {
				p.load(new java.io.InputStreamReader(in, StandardCharsets.UTF_8));
				return p.getProperty("update.url", DEFAULT_URL).trim();
			} catch (IOException e) {
				LOG.warn("Can't read {}", file, e);
			}
		}
		return DEFAULT_URL;
	}

	/** Downloads through the window; null when the player skipped it or it failed. */
	private static Path download(Remote remote, Path target, Path cached) throws Exception {
		Path tmp = target.resolveSibling(target.getFileName() + ".mhnew-" + ProcessHandle.current().pid());
		Path job = Files.createTempDirectory("minehouse-loader").resolve("job.txt");
		String from = cached == null ? "" : versionOf(cached);
		Files.writeString(job, from + "\t" + remote.version() + "\tnone\tmod\n"
			+ remote.url() + "\t" + remote.sha512() + "\t" + remote.size() + "\t" + tmp + "\tminehouse-client-" + remote.version() + ".jar\n",
			StandardCharsets.UTF_8);
		int code = BootWindow.runFor(job);
		LOG.info("Update window finished with code {}", code);
		try {
			if (code == BootWindow.DONE && Files.isRegularFile(tmp) && Files.size(tmp) == remote.size() && remote.sha512().equals(sha512(tmp))) {
				Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
				LOG.info("MineHouse mod {} -> {}", from.isEmpty() ? "none" : from, remote.version());
				return target;
			}
		} finally {
			Files.deleteIfExists(tmp);
		}
		if (code == BootWindow.DONE) {
			LOG.warn("The downloaded MineHouse mod didn't check out");
		}
		return null;
	}

	/** The newest minehouse-client-<version>.jar in the folder (null: none). */
	static Path newestCached(Path dir) {
		if (!Files.isDirectory(dir)) {
			return null;
		}
		try (Stream<Path> s = Files.list(dir)) {
			return s.filter(p -> p.getFileName().toString().startsWith(PREFIX) && p.getFileName().toString().endsWith(".jar"))
				.filter(Files::isRegularFile)
				.max((a, b) -> compare(versionOf(a), versionOf(b)))
				.orElse(null);
		} catch (IOException e) {
			return null;
		}
	}

	static String versionOf(Path jar) {
		String n = jar.getFileName().toString();
		return n.substring(PREFIX.length(), n.length() - ".jar".length());
	}

	/** Dotted numbers; anything unparsable sorts first. */
	static int compare(String a, String b) {
		int[] x = parse(a);
		int[] y = parse(b);
		if (x == null || y == null) {
			return x == null ? (y == null ? a.compareTo(b) : -1) : 1;
		}
		for (int i = 0; i < Math.max(x.length, y.length); i++) {
			int p = i < x.length ? x[i] : 0;
			int q = i < y.length ? y[i] : 0;
			if (p != q) {
				return Integer.compare(p, q);
			}
		}
		return 0;
	}

	private static int[] parse(String v) {
		String[] parts = v.split("[-+]", 2)[0].split("\\.");
		int[] out = new int[parts.length];
		try {
			for (int i = 0; i < parts.length; i++) {
				out[i] = Integer.parseInt(parts[i]);
			}
		} catch (NumberFormatException e) {
			return null;
		}
		return out;
	}

	/** Old versions and leftovers go; a jar another running game still holds stays (Windows). */
	private static void cleanup(Path dir, Path keep) {
		try (Stream<Path> s = Files.list(dir)) {
			for (Path p : s.toList()) {
				String n = p.getFileName().toString();
				if (!p.equals(keep) && n.startsWith(PREFIX) && Files.isRegularFile(p)) {
					try {
						Files.deleteIfExists(p);
					} catch (IOException ignored) {
						// in use by another game, next time
					}
				}
			}
		} catch (IOException ignored) {
			// nothing to clean
		}
	}

	static String sha512(Path file) throws IOException {
		try {
			MessageDigest md = MessageDigest.getInstance("SHA-512");
			try (InputStream in = Files.newInputStream(file)) {
				byte[] buf = new byte[65536];
				int n;
				while ((n = in.read(buf)) > 0) {
					md.update(buf, 0, n);
				}
			}
			return HexFormat.of().formatHex(md.digest());
		} catch (java.security.NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}

	// ---- plugging it in ---------------------------------------------------------

	private static void load(Path jar) throws Exception {
		jar = jar.toAbsolutePath().normalize();
		FileSystem fs = FileSystems.newFileSystem(jar); // kept open: it is this mod's files from now on
		Path root = fs.getRootDirectories().iterator().next();
		JsonObject meta = JsonParser.parseString(Files.readString(root.resolve("fabric.mod.json"), StandardCharsets.UTF_8)).getAsJsonObject();
		check(meta);
		String version = meta.get("version").getAsString();

		// Nested jars (Loom's include, e.g. jcodec): out next to the mod, then on the classpath.
		List<Path> libs = new ArrayList<>();
		if (meta.has("jars")) {
			Path libDir = jar.resolveSibling("libs-" + version);
			for (JsonElement e : meta.getAsJsonArray("jars")) {
				String file = e.getAsJsonObject().get("file").getAsString();
				Path inner = root.resolve(file);
				Path out = libDir.resolve(inner.getFileName().toString());
				if (!Files.isRegularFile(out) || Files.size(out) != Files.size(inner)) {
					Files.createDirectories(libDir);
					Path tmp = out.resolveSibling(out.getFileName() + ".tmp-" + ProcessHandle.current().pid());
					Files.copy(inner, tmp, StandardCopyOption.REPLACE_EXISTING);
					Files.move(tmp, out, StandardCopyOption.REPLACE_EXISTING);
				}
				libs.add(out);
			}
		}
		cleanupLibs(jar.getParent(), "libs-" + version);

		for (Path lib : libs) {
			FabricLauncherBase.getLauncher().addToClassPath(lib);
		}
		FabricLauncherBase.getLauncher().addToClassPath(jar);
		takeRoots(root);
		present(meta, version);

		Set<String> before = new java.util.HashSet<>();
		for (Config c : Mixins.getConfigs()) {
			before.add(c.getName());
		}
		for (String config : mixinConfigs(meta, FabricLoader.getInstance().getEnvironmentType())) {
			Mixins.addConfiguration(config);
		}
		for (Config c : Mixins.getConfigs()) {
			if (!before.contains(c.getName())) {
				IMixinConfig config = c.getConfig();
				config.decorate(FabricUtil.KEY_MOD_ID, ID);
				config.decorate(FabricUtil.KEY_COMPATIBILITY, FabricUtil.COMPATIBILITY_LATEST);
			}
		}

		JsonObject eps = meta.has("entrypoints") ? meta.getAsJsonObject("entrypoints") : new JsonObject();
		for (Map.Entry<String, JsonElement> e : eps.entrySet()) {
			List<String> names = new ArrayList<>();
			for (JsonElement v : e.getValue().getAsJsonArray()) {
				names.add(entrypointName(v));
			}
			ENTRYPOINTS.put(e.getKey(), names);
		}

		System.setProperty(PROP_BOOT_JAR, ownJar());
		System.setProperty(PROP_CLIENT_JAR, jar.toString());
		System.setProperty(PROP_CLIENT_VERSION, version);
		loaded = true;
		LOG.info("Loaded MineHouse {} from {}", version, jar);
	}

	/** What the loader can't do for a jar it adds itself: refuse instead of half-working. */
	static void check(JsonObject meta) {
		if (!ID.equals(meta.has("id") ? meta.get("id").getAsString() : "")) {
			throw new IllegalArgumentException("not the MineHouse mod: " + meta.get("id"));
		}
		for (String key : List.of("accessWidener", "classTweakers", "languageAdapters")) {
			if (meta.has(key)) {
				throw new IllegalArgumentException("the MineHouse mod uses " + key + ", which the loader can't apply");
			}
		}
		if (meta.has("entrypoints")) {
			for (Map.Entry<String, JsonElement> e : meta.getAsJsonObject("entrypoints").entrySet()) {
				if (!Set.of("preLaunch", "main", "client").contains(e.getKey())) {
					throw new IllegalArgumentException("the loader doesn't run '" + e.getKey() + "' entrypoints");
				}
			}
		}
	}

	/** The mod's mixin configs for this side: strings, or {config, environment}. */
	static List<String> mixinConfigs(JsonObject meta, EnvType side) {
		List<String> out = new ArrayList<>();
		if (!meta.has("mixins")) {
			return out;
		}
		JsonArray arr = meta.getAsJsonArray("mixins");
		for (JsonElement e : arr) {
			if (e.isJsonPrimitive()) {
				out.add(e.getAsString());
				continue;
			}
			JsonObject o = e.getAsJsonObject();
			String env = o.has("environment") ? o.get("environment").getAsString() : "*";
			if (env.equals("*") || env.equalsIgnoreCase(side.name())) {
				out.add(o.get("config").getAsString());
			}
		}
		return out;
	}

	static String entrypointName(JsonElement v) {
		String name;
		if (v.isJsonPrimitive()) {
			name = v.getAsString();
		} else {
			JsonObject o = v.getAsJsonObject();
			if (o.has("adapter") && !"default".equals(o.get("adapter").getAsString())) {
				throw new IllegalArgumentException("the loader runs only plain Java entrypoints: " + o);
			}
			name = o.get("value").getAsString();
		}
		if (name.contains("::")) {
			throw new IllegalArgumentException("the loader runs only entrypoint classes: " + name);
		}
		return name;
	}

	/**
	 * Makes the mod's files this mod's files: Fabric's resource loader, getModContainer(...).findPath
	 * and friends read ModContainer roots. Fabric internals (ModContainerImpl.roots): when that
	 * changes, the code still runs, only textures and texts of the mod go missing, so it's logged loudly.
	 */
	private static void takeRoots(Path root) {
		ModContainer self = FabricLoader.getInstance().getModContainer(ID).orElseThrow();
		try {
			List<Path> own = self.getRootPaths();
			List<Path> roots = new ArrayList<>();
			roots.add(root);
			roots.addAll(own);
			Field f = self.getClass().getDeclaredField("roots");
			f.setAccessible(true);
			f.set(self, java.util.Collections.unmodifiableList(roots));
			if (!self.getRootPaths().contains(root)) {
				throw new IllegalStateException("roots didn't stick");
			}
		} catch (Exception e) {
			LOG.error("Can't give the MineHouse mod its files (assets will be missing): Fabric Loader changed?", e);
		}
	}

	/**
	 * Mod Menu and the game's mods list show this container, which is the loader's: it would say
	 * "MineHouse 2.0.0" (the loader) whatever mod got loaded. Give it the mod's version and
	 * description instead, with the loader's version at the end. Same Fabric internals caveat as
	 * {@link #takeRoots}: if it fails, only the list shows the loader's version.
	 */
	private static void present(JsonObject meta, String version) {
		ModContainer self = FabricLoader.getInstance().getModContainer(ID).orElseThrow();
		try {
			LoaderModMetadata info = (LoaderModMetadata) self.getMetadata();
			String loaderVersion = info.getVersion().getFriendlyString();
			String description = describe(meta.has("description") ? meta.get("description").getAsString() : "", loaderVersion);
			info.setVersion(Version.parse(version));
			Field f = info.getClass().getDeclaredField("description");
			f.setAccessible(true);
			f.set(info, description);
			LOG.info("Mods list: {} {}", self.getMetadata().getName(), self.getMetadata().getVersion().getFriendlyString());
		} catch (Throwable e) {
			LOG.warn("Can't show MineHouse {} in the mods list (it shows the loader's version): Fabric Loader changed?", version, e);
		}
	}

	/** The mod's description plus which loader brought it. */
	static String describe(String modDescription, String loaderVersion) {
		String tail = Tr.s("Загрузчик " + loaderVersion + ": ставит последнюю версию мода перед запуском игры (папка minehouse/client).",
				"Loader " + loaderVersion + ": installs the latest version of the mod before the game starts (folder minehouse/client).");
		return modDescription.isBlank() ? tail : modDescription + "\n\n" + tail;
	}

	private static void cleanupLibs(Path dir, String keep) {
		try (Stream<Path> s = Files.list(dir)) {
			for (Path p : s.toList()) {
				String n = p.getFileName().toString();
				if (Files.isDirectory(p) && n.startsWith("libs-") && !n.equals(keep)) {
					try (Stream<Path> files = Files.list(p)) {
						for (Path f : files.toList()) {
							Files.deleteIfExists(f);
						}
						Files.deleteIfExists(p);
					} catch (IOException ignored) {
						// in use by another game
					}
				}
			}
		} catch (IOException ignored) {
			// nothing to clean
		}
	}

	private static String ownJar() {
		try {
			return Path.of(Boot.class.getProtectionDomain().getCodeSource().getLocation().toURI()).toString();
		} catch (Exception e) {
			return "";
		}
	}

	// ---- entrypoints --------------------------------------------------------------

	interface Call<T> {
		void run(T t);
	}

	static <T> void runEntrypoints(String key, Class<T> type, Call<T> call) {
		runEntrypoints(null, key, type, call);
	}

	private static <T> void runEntrypoints(Path jar, String key, Class<T> type, Call<T> call) {
		List<String> names = ENTRYPOINTS.getOrDefault(key, List.of());
		for (String name : names) {
			T instance;
			try {
				Class<?> c = Class.forName(name, true, Boot.class.getClassLoader());
				instance = type.cast(c.getDeclaredConstructor().newInstance());
			} catch (ReflectiveOperationException e) {
				throw new RuntimeException("MineHouse " + key + " entrypoint " + name + " can't be created", e);
			}
			call.run(instance);
		}
	}
}
