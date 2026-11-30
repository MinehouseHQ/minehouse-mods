package pro.minehouse.menu;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayOutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Preloading the MineHouse server pack, see {@link ServerPack}. */
class ServerPackTest {
	private static final UUID ID = UUID.fromString("0f0e5e2a-1b9e-3f43-b7b6-8a3a3e0f6c11");

	@TempDir
	Path tmp;

	@Test
	void recognisesOnlyMineHousePolymerUrls() {
		assertEquals("http://play.minehouse.pro:25524",
			ServerPack.mineHouseBase("http://play.minehouse.pro:25524/eu.pb4.polymer.autohost/polymer/resources+abc.zip"));
		assertEquals("http://staging.minehouse.pro:25524",
			ServerPack.mineHouseBase("http://staging.minehouse.pro:25524/eu.pb4.polymer.autohost/polymer/resources+abc.zip"));
		assertNull(ServerPack.mineHouseBase("http://evil.example:25524/eu.pb4.polymer.autohost/polymer/resources+abc.zip"));
		assertNull(ServerPack.mineHouseBase("http://notminehouse.pro/eu.pb4.polymer.autohost/x"));
		assertNull(ServerPack.mineHouseBase("https://www.minehouse.pro/resourcepack/steel.zip"));
		assertNull(ServerPack.mineHouseBase("not a url"));
	}

	@Test
	void normalizesHashes() {
		assertEquals("0123456789abcdef0123456789abcdef01234567",
			ServerPack.normalize(" 0123456789ABCDEF0123456789abcdef01234567 "));
		assertNull(ServerPack.normalize(""));
		assertNull(ServerPack.normalize("1234"));
		assertNull(ServerPack.normalize(null));
	}

	@Test
	void prefetchesNewPackAndPreloadsItAtStartup() throws Exception {
		byte[] pack = zip("{\"pack\":{\"pack_format\":80,\"description\":\"test\"}}");
		String sha1 = sha1(pack);
		AtomicInteger downloads = new AtomicInteger();
		HttpServer server = autohost(pack, sha1, downloads);
		try {
			ServerPack.useDirs(this.tmp.resolve("ours"), this.tmp.resolve("downloads"));
			String base = "http://127.0.0.1:" + server.getAddress().getPort();
			ServerPack.prefetchNow(base, ServerPack.State.EMPTY);
			assertEquals(1, downloads.get());
			assertTrue(Files.isRegularFile(ServerPack.file(sha1)));
			assertEquals(sha1, ServerPack.readState().sha1());
			assertEquals(ID.toString(), ServerPack.readState().id());

			// Next launch: same hash, nothing downloaded again.
			ServerPack.prefetchNow(base, ServerPack.readState());
			assertEquals(1, downloads.get());

			ServerPack.initializeForTest();
			assertEquals(sha1, ServerPack.activeSha1());
		} finally {
			server.stop(0);
		}
	}

	@Test
	void ignoresPackWithWrongHash() throws Exception {
		byte[] pack = zip("{}");
		String claimed = "0123456789abcdef0123456789abcdef01234567";
		HttpServer server = autohost(pack, claimed, new AtomicInteger());
		try {
			ServerPack.useDirs(this.tmp.resolve("ours"), this.tmp.resolve("downloads"));
			ServerPack.prefetchNow("http://127.0.0.1:" + server.getAddress().getPort(), ServerPack.State.EMPTY);
			assertFalse(Files.exists(ServerPack.file(claimed)));
			ServerPack.initializeForTest();
			assertNull(ServerPack.activeSha1());
		} finally {
			server.stop(0);
		}
	}

	/** Polymer rewrote the pack mid-download: fewer bytes than promised, connection left open. */
	@Test
	void stalledDownloadTimesOut() throws Exception {
		byte[] pack = zip("{}");
		String sha1 = sha1(pack);
		HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.setExecutor(java.util.concurrent.Executors.newCachedThreadPool());
		server.createContext("/eu.pb4.polymer.autohost/minehouse/pack_info", ex -> {
			byte[] body = ("{\"id\":\"" + ID + "\",\"sha1\":\"" + sha1 + "\"}").getBytes(StandardCharsets.UTF_8);
			ex.sendResponseHeaders(200, body.length);
			ex.getResponseBody().write(body);
			ex.close();
		});
		server.createContext("/eu.pb4.polymer.autohost/polymer/resources", ex -> {
			ex.sendResponseHeaders(200, 100_000);
			ex.getResponseBody().write(pack, 0, 10);
			ex.getResponseBody().flush();
			try {
				Thread.sleep(10_000);
			} catch (InterruptedException ignored) {
			}
		});
		server.start();
		int old = ServerPack.prefetchReadTimeoutMs;
		ServerPack.prefetchReadTimeoutMs = 500;
		try {
			ServerPack.useDirs(this.tmp.resolve("ours"), this.tmp.resolve("downloads"));
			long start = System.nanoTime();
			assertThrows(java.net.SocketTimeoutException.class,
				() -> ServerPack.prefetchNow("http://127.0.0.1:" + server.getAddress().getPort(), ServerPack.State.EMPTY));
			assertTrue(System.nanoTime() - start < 5_000_000_000L, "gave up long before the server did");
			assertFalse(Files.exists(ServerPack.file(sha1)));
		} finally {
			ServerPack.prefetchReadTimeoutMs = old;
			server.stop(0);
		}
	}

	@Test
	void noPackInfoOnServerIsFine() throws Exception {
		HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/", ex -> {
			ex.sendResponseHeaders(403, -1);
			ex.close();
		});
		server.start();
		try {
			ServerPack.useDirs(this.tmp.resolve("ours"), this.tmp.resolve("downloads"));
			ServerPack.prefetchNow("http://127.0.0.1:" + server.getAddress().getPort(), ServerPack.State.EMPTY);
			assertNull(ServerPack.readState().sha1());
		} finally {
			server.stop(0);
		}
	}

	@Test
	void adoptsPackVanillaDownloaded() throws Exception {
		byte[] pack = zip("{}");
		String sha1 = sha1(pack);
		Path vanilla = this.tmp.resolve("downloads").resolve(ID.toString()).resolve(sha1);
		Files.createDirectories(vanilla.getParent());
		Files.write(vanilla, pack);
		ServerPack.useDirs(this.tmp.resolve("ours"), this.tmp.resolve("downloads"));
		assertEquals(ServerPack.file(sha1), ServerPack.find(sha1, ID.toString()));
		assertTrue(Files.isRegularFile(ServerPack.file(sha1)));

		// A corrupted vanilla copy is not adopted.
		Files.write(this.tmp.resolve("downloads").resolve(ID.toString()).resolve("1111111111111111111111111111111111111111"), pack);
		assertNull(ServerPack.find("1111111111111111111111111111111111111111", ID.toString()));
	}

	@Test
	void keepsStateAcrossLaunches() {
		ServerPack.useDirs(this.tmp.resolve("ours"), this.tmp.resolve("downloads"));
		assertNull(ServerPack.readState().sha1());
		ServerPack.writeState(new ServerPack.State("http://play.minehouse.pro:25524", ID.toString(), "ABCDEF0123456789abcdef0123456789abcdef01"));
		ServerPack.State state = ServerPack.readState();
		assertEquals("http://play.minehouse.pro:25524", state.base());
		assertEquals("abcdef0123456789abcdef0123456789abcdef01", state.sha1());
	}

	@Test
	void remembersEachServerSeparately() {
		ServerPack.useDirs(this.tmp.resolve("ours"), this.tmp.resolve("downloads"));
		String main = "http://play.minehouse.pro:25524";
		String test = "http://test.minehouse.pro:25524";
		String a = "a".repeat(40);
		String b = "b".repeat(40);
		ServerPack.update(s -> s.with(main, ID.toString(), a, true));
		ServerPack.update(s -> s.with(test, ID.toString(), b, true));
		ServerPack.State state = ServerPack.readState();
		assertEquals(test, state.base());
		assertEquals(b, state.sha1());
		assertEquals(a, state.known().get(main).sha1());
		// The last joined server goes first, the others are prefetched too.
		assertEquals(java.util.List.of(test, main), ServerPack.prefetchBases(state, main));

		// A prefetch of another server keeps the current one current.
		ServerPack.update(s -> s.with(main, ID.toString(), "c".repeat(40), false));
		state = ServerPack.readState();
		assertEquals(test, state.base());
		assertEquals(b, state.sha1());
		assertEquals("c".repeat(40), state.known().get(main).sha1());

		// Old state files (one server, no map) still read.
		ServerPack.writeState(new ServerPack.State(main, ID.toString(), a));
		assertEquals(java.util.List.of(main), ServerPack.prefetchBases(ServerPack.readState(), null));
		assertEquals(java.util.List.of(main), ServerPack.prefetchBases(ServerPack.State.EMPTY, main));
	}

	@Test
	void forgetsOldestServerBeyondLimit() {
		ServerPack.State state = ServerPack.State.EMPTY;
		for (int i = 0; i < ServerPack.MAX_SERVERS + 2; i++) {
			state = state.with("http://s" + i + ".minehouse.pro:25524", null, String.valueOf(i).repeat(40), i == 0);
		}
		assertEquals(ServerPack.MAX_SERVERS, state.known().size());
		// The current server is never dropped.
		assertTrue(state.known().containsKey("http://s0.minehouse.pro:25524"));
	}

	@Test
	void latePrefetchAsksToApplyInMenu() throws Exception {
		byte[] old = zip("{\"pack\":{\"pack_format\":80,\"description\":\"old\"}}");
		byte[] pack = zip("{\"pack\":{\"pack_format\":80,\"description\":\"new\"}}");
		String oldSha1 = sha1(old);
		String sha1 = sha1(pack);
		AtomicInteger downloads = new AtomicInteger();
		HttpServer server = autohost(pack, sha1, downloads);
		try {
			ServerPack.useDirs(this.tmp.resolve("ours"), this.tmp.resolve("downloads"));
			String base = "http://127.0.0.1:" + server.getAddress().getPort();
			// The game started with the previous pack...
			Files.createDirectories(ServerPack.file(oldSha1).getParent());
			Files.write(ServerPack.file(oldSha1), old);
			ServerPack.writeState(new ServerPack.State(base, ID.toString(), oldSha1));
			ServerPack.initializeForTest();
			assertEquals(oldSha1, ServerPack.activeSha1());
			assertFalse(ServerPack.pendingApply());
			// ...and the new one arrives later: it is to be applied in the menu.
			ServerPack.prefetchNow(base, ServerPack.readState());
			assertEquals(1, downloads.get());
			assertTrue(ServerPack.pendingApply());
		} finally {
			server.stop(0);
		}
	}

	/** The modpack brought the server's current pack: nothing is downloaded, it is used as is. */
	@Test
	void bundledPackMeansNoDownload() throws Exception {
		byte[] pack = zip("{\"pack\":{\"pack_format\":80,\"description\":\"bundled\"}}");
		String sha1 = sha1(pack);
		AtomicInteger downloads = new AtomicInteger();
		HttpServer server = autohost(pack, sha1, downloads);
		try {
			ServerPack.useDirs(this.tmp.resolve("ours"), this.tmp.resolve("downloads"));
			Files.write(ServerPack.bundledFile(), pack);
			assertEquals(this.tmp.resolve("bundled-pack.zip"), ServerPack.bundledFile());
			String base = "http://127.0.0.1:" + server.getAddress().getPort();
			ServerPack.prefetchNow(base, ServerPack.State.EMPTY);
			assertEquals(0, downloads.get());
			assertFalse(Files.exists(ServerPack.file(sha1)), "no second copy in the cache");
			assertEquals(sha1, ServerPack.readState().sha1());
			ServerPack.initializeForTest();
			assertEquals(sha1, ServerPack.activeSha1());
		} finally {
			server.stop(0);
		}
	}

	/** First launch after install, server unreachable: the game still starts with the modpack's pack. */
	@Test
	void freshInstallStartsWithBundledPack() throws Exception {
		byte[] pack = zip("{}");
		ServerPack.useDirs(this.tmp.resolve("ours"), this.tmp.resolve("downloads"));
		Files.write(ServerPack.bundledFile(), pack);
		ServerPack.initializeForTest();
		assertEquals(sha1(pack), ServerPack.activeSha1());
	}

	/** The server moved on since the site was built: the new pack is fetched as before and wins. */
	@Test
	void staleBundledPackIsOvertaken() throws Exception {
		byte[] bundled = zip("{\"pack\":{\"pack_format\":80,\"description\":\"old\"}}");
		byte[] pack = zip("{\"pack\":{\"pack_format\":80,\"description\":\"new\"}}");
		String sha1 = sha1(pack);
		AtomicInteger downloads = new AtomicInteger();
		HttpServer server = autohost(pack, sha1, downloads);
		try {
			ServerPack.useDirs(this.tmp.resolve("ours"), this.tmp.resolve("downloads"));
			Files.write(ServerPack.bundledFile(), bundled);
			ServerPack.prefetchNow("http://127.0.0.1:" + server.getAddress().getPort(), ServerPack.State.EMPTY);
			assertEquals(1, downloads.get());
			ServerPack.initializeForTest();
			assertEquals(sha1, ServerPack.activeSha1());
			assertTrue(Files.isRegularFile(ServerPack.bundledFile()), "the launcher's file stays");
		} finally {
			server.stop(0);
		}
	}

	/** A modpack pack that broke a reload is left on disk (the launcher owns it) but not offered again. */
	@Test
	void brokenBundledPackIsNotOfferedAgain() throws Exception {
		byte[] pack = zip("{}");
		ServerPack.useDirs(this.tmp.resolve("ours"), this.tmp.resolve("downloads"));
		Files.write(ServerPack.bundledFile(), pack);
		ServerPack.initializeForTest();
		assertEquals(sha1(pack), ServerPack.activeSha1());
		ServerPack.onRecovery();
		assertNull(ServerPack.activeSha1());
		assertTrue(Files.isRegularFile(ServerPack.bundledFile()));
		assertNull(ServerPack.bundledSha1());
		assertNull(ServerPack.find(sha1(pack), null));

		// A new pack from the modpack is fine again.
		byte[] next = zip("{\"pack\":{\"pack_format\":80,\"description\":\"next\"}}");
		Files.write(ServerPack.bundledFile(), next);
		assertEquals(sha1(next), ServerPack.bundledSha1());
	}

	/** A test deploy changed a few files: only those come over, the new pack is rebuilt locally. */
	@Test
	void rebuildsNewPackFromDelta() throws Exception {
		java.util.Map<String, String> oldFiles = new java.util.LinkedHashMap<>();
		oldFiles.put("pack.mcmeta", "{\"pack\":{\"pack_format\":80,\"description\":\"x\"}}");
		oldFiles.put("assets/a.json", "same");
		oldFiles.put("assets/gone.json", "removed in the new pack");
		oldFiles.put("assets/b.json", "old b");
		java.util.Map<String, String> newFiles = new java.util.LinkedHashMap<>(oldFiles);
		newFiles.remove("assets/gone.json");
		newFiles.put("assets/b.json", "new b");
		newFiles.put("assets/c.json", "added");
		byte[] old = zipOf(oldFiles);
		byte[] pack = zipOf(newFiles);
		String oldSha1 = sha1(old);
		String sha1 = sha1(pack);
		byte[] delta = delta(oldSha1, sha1, newFiles, java.util.List.of("assets/b.json", "assets/c.json"), false);

		AtomicInteger downloads = new AtomicInteger();
		HttpServer server = autohost(pack, sha1, downloads, oldSha1, delta);
		try {
			ServerPack.useDirs(this.tmp.resolve("ours"), this.tmp.resolve("downloads"));
			Files.createDirectories(ServerPack.file(oldSha1).getParent());
			Files.write(ServerPack.file(oldSha1), old);
			ServerPack.prefetchNow("http://127.0.0.1:" + server.getAddress().getPort(), ServerPack.State.EMPTY);
			assertEquals(0, downloads.get(), "the whole pack is not downloaded");
			Path rebuilt = ServerPack.file(sha1);
			assertTrue(Files.isRegularFile(rebuilt));
			try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(rebuilt.toFile())) {
				assertEquals(newFiles.size(), zip.size());
				for (var e : newFiles.entrySet()) {
					assertEquals(e.getValue(), new String(zip.getInputStream(zip.getEntry(e.getKey())).readAllBytes(), StandardCharsets.UTF_8));
				}
			}
			ServerPack.initializeForTest();
			assertEquals(sha1, ServerPack.activeSha1());
		} finally {
			server.stop(0);
		}
	}

	/** A delta that doesn't add up is thrown away and the whole pack comes as before. */
	@Test
	void brokenDeltaFallsBackToWholePack() throws Exception {
		java.util.Map<String, String> oldFiles = java.util.Map.of("pack.mcmeta", "{}", "a", "1");
		java.util.Map<String, String> newFiles = java.util.Map.of("pack.mcmeta", "{}", "a", "2");
		byte[] old = zipOf(oldFiles);
		byte[] pack = zipOf(newFiles);
		String oldSha1 = sha1(old);
		String sha1 = sha1(pack);
		byte[] delta = delta(oldSha1, sha1, newFiles, java.util.List.of("a"), true);
		AtomicInteger downloads = new AtomicInteger();
		HttpServer server = autohost(pack, sha1, downloads, oldSha1, delta);
		try {
			ServerPack.useDirs(this.tmp.resolve("ours"), this.tmp.resolve("downloads"));
			Files.createDirectories(ServerPack.file(oldSha1).getParent());
			Files.write(ServerPack.file(oldSha1), old);
			ServerPack.prefetchNow("http://127.0.0.1:" + server.getAddress().getPort(), ServerPack.State.EMPTY);
			assertEquals(1, downloads.get());
			assertEquals(sha1, ServerPack.sha1(ServerPack.file(sha1)));
		} finally {
			server.stop(0);
		}
	}

	/** Same format as MineHouse Ambient's PackDelta; {@code corrupt} breaks one CRC. */
	private static byte[] delta(String base, String target, java.util.Map<String, String> files, java.util.List<String> carried, boolean corrupt) throws Exception {
		com.google.gson.JsonObject entries = new com.google.gson.JsonObject();
		for (var e : files.entrySet()) {
			byte[] data = e.getValue().getBytes(StandardCharsets.UTF_8);
			java.util.zip.CRC32 crc = new java.util.zip.CRC32();
			crc.update(data);
			com.google.gson.JsonArray a = new com.google.gson.JsonArray();
			a.add(corrupt && carried.contains(e.getKey()) ? crc.getValue() ^ 1 : crc.getValue());
			a.add(data.length);
			entries.add(e.getKey(), a);
		}
		com.google.gson.JsonObject index = new com.google.gson.JsonObject();
		index.addProperty("format", 1);
		index.addProperty("base", base);
		index.addProperty("target", target);
		index.add("entries", entries);
		java.util.Map<String, String> out = new java.util.LinkedHashMap<>();
		out.put(PackDelta.INDEX, index.toString());
		for (String name : carried) {
			out.put(name, files.get(name));
		}
		return zipOf(out);
	}

	private static byte[] zipOf(java.util.Map<String, String> files) throws Exception {
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
			for (var e : files.entrySet()) {
				zip.putNextEntry(new ZipEntry(e.getKey()));
				zip.write(e.getValue().getBytes(StandardCharsets.UTF_8));
				zip.closeEntry();
			}
		}
		return bytes.toByteArray();
	}

	private static HttpServer autohost(byte[] pack, String sha1, AtomicInteger downloads, String oldSha1, byte[] delta) throws Exception {
		HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/eu.pb4.polymer.autohost/minehouse/pack_info", ex -> {
			byte[] body = ("{\"id\":\"" + ID + "\",\"sha1\":\"" + sha1 + "\",\"deltas\":{\"" + oldSha1
				+ "\":\"minehouse/delta_0+x.zip\"}}").getBytes(StandardCharsets.UTF_8);
			ex.sendResponseHeaders(200, body.length);
			ex.getResponseBody().write(body);
			ex.close();
		});
		server.createContext("/eu.pb4.polymer.autohost/minehouse/delta_0", ex -> {
			ex.sendResponseHeaders(200, delta.length);
			ex.getResponseBody().write(delta);
			ex.close();
		});
		server.createContext("/eu.pb4.polymer.autohost/polymer/resources", ex -> {
			downloads.incrementAndGet();
			ex.sendResponseHeaders(200, pack.length);
			ex.getResponseBody().write(pack);
			ex.close();
		});
		server.start();
		return server;
	}

	/** Polymer autohost: serves anything under its prefix, the part after '+' is ignored. */
	private static HttpServer autohost(byte[] pack, String announcedSha1, AtomicInteger downloads) throws Exception {
		HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/eu.pb4.polymer.autohost/minehouse/pack_info", ex -> {
			byte[] body = ("{\"id\":\"" + ID + "\",\"sha1\":\"" + announcedSha1 + "\"}").getBytes(StandardCharsets.UTF_8);
			ex.sendResponseHeaders(200, body.length);
			ex.getResponseBody().write(body);
			ex.close();
		});
		server.createContext("/eu.pb4.polymer.autohost/polymer/resources", ex -> {
			downloads.incrementAndGet();
			ex.sendResponseHeaders(200, pack.length);
			ex.getResponseBody().write(pack);
			ex.close();
		});
		server.start();
		return server;
	}

	private static byte[] zip(String mcmeta) throws Exception {
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
			zip.putNextEntry(new ZipEntry("pack.mcmeta"));
			zip.write(mcmeta.getBytes(StandardCharsets.UTF_8));
			zip.closeEntry();
		}
		return bytes.toByteArray();
	}

	private static String sha1(byte[] data) throws Exception {
		return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(data));
	}
}
