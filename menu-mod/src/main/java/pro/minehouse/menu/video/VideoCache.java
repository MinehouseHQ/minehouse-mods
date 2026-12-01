package pro.minehouse.menu.video;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Pattern;

import com.google.gson.Gson;

import net.fabricmc.loader.api.FabricLoader;

import pro.minehouse.menu.MinehouseMenu;
import pro.minehouse.menu.intro.Intro;

/**
 * Videos from the site, kept in config/minehouse-videos/&lt;id&gt;/ (video.json and its files).
 * Only from minehouse.pro over https, at most {@link #MAX_BYTES} a file; a new version on the site
 * replaces the old one. One download per video at a time, on its own thread.
 */
final class VideoCache {
	enum State {
		LOADING, READY, FAILED
	}

	static final class Job {
		final String id;
		final String base;
		final Path dir;
		volatile State state = State.LOADING;
		volatile long done;
		volatile long total;
		volatile Intro.Meta meta;
		final long created = System.nanoTime();

		Job(String id, String base, Path dir) {
			this.id = id;
			this.base = base;
			this.dir = dir;
		}

		/** 0..1 of the download, or -1 while the size is not known. */
		float progress() {
			long t = this.total;
			return t <= 0 ? -1f : Math.min(1f, this.done / (float) t);
		}
	}

	static final long MAX_BYTES = 200L << 20;
	private static final Pattern ID = Pattern.compile("[a-z0-9_-]{1,32}");
	private static final Pattern FILE = Pattern.compile("[A-Za-z0-9_-][A-Za-z0-9_.-]{0,63}");
	private static final Gson GSON = new Gson();
	private static final Map<String, Job> JOBS = new HashMap<>();
	private static HttpClient http;

	private VideoCache() {
	}

	/** Only our site: the server must not be able to point the client anywhere else. */
	static boolean allowed(String url) {
		return url.startsWith("https://www.minehouse.pro/") || url.startsWith("https://minehouse.pro/");
	}

	/** The video's job: ready, still loading, or started now; null if the message is not acceptable. */
	static synchronized Job ensure(String id, String url) {
		if (id == null || url == null || !ID.matcher(id).matches() || !allowed(url) || url.contains("..") || url.contains("?") || url.contains("#")) {
			MinehouseMenu.LOG.warn("Video {} from {} is not allowed", id, url);
			return null;
		}
		String base = url.endsWith("/") ? url : url + "/";
		Job job = JOBS.get(id);
		// A ready job is asked again after a while: the site may have a new version by now, and playing (and
		// reporting) the old one would make the server offer the new one again and again.
		boolean stale = job != null && job.state == State.READY && System.nanoTime() - job.created > 10L * 60 * 1_000_000_000L;
		if (job != null && job.base.equals(base) && job.state != State.FAILED && !stale) {
			return job;
		}
		Job next = new Job(id, base, FabricLoader.getInstance().getConfigDir().resolve("minehouse-videos").resolve(id));
		JOBS.put(id, next);
		Thread t = new Thread(() -> load(next), "MineHouse video " + id);
		t.setDaemon(true);
		t.start();
		return next;
	}

	private static synchronized HttpClient client() {
		if (http == null) {
			http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).followRedirects(HttpClient.Redirect.NORMAL).build();
		}
		return http;
	}

	private static void load(Job job) {
		try {
			String raw = new String(get(job, job.base + "video.json", 64 * 1024, null), StandardCharsets.UTF_8);
			Intro.Meta meta = GSON.fromJson(raw, Intro.Meta.class);
			if (meta == null || meta.version() == null || meta.frames() <= 0 || meta.gop() <= 0 || meta.fps() <= 0 || meta.width() <= 0
					|| meta.height() <= 0 || meta.width() > 3840 || meta.height() > 2160 || !name(meta.video()) || (meta.audio() != null && !name(meta.audio()))) {
				throw new IOException("bad video.json: " + raw);
			}
			Files.createDirectories(job.dir);
			Path local = job.dir.resolve("video.json");
			if (Files.isRegularFile(local) && Files.isRegularFile(job.dir.resolve(meta.video())) && (meta.audio() == null || Files.isRegularFile(job.dir.resolve(meta.audio())))) {
				Intro.Meta have = GSON.fromJson(Files.readString(local, StandardCharsets.UTF_8), Intro.Meta.class);
				if (have != null && meta.version().equals(have.version())) {
					job.meta = meta;
					job.state = State.READY;
					return;
				}
			}
			Files.deleteIfExists(local); // written last: a half-downloaded folder is never taken as ready
			job.total = -1;
			fetch(job, meta.video());
			if (meta.audio() != null) {
				fetch(job, meta.audio());
			}
			Files.writeString(local, raw, StandardCharsets.UTF_8);
			job.meta = meta;
			job.state = State.READY;
			MinehouseMenu.LOG.info("Video {} {} downloaded ({} bytes)", job.id, meta.version(), job.done);
		} catch (Exception e) {
			MinehouseMenu.LOG.warn("Can't download video {}: {}", job.id, e.toString());
			job.state = State.FAILED;
		}
	}

	private static boolean name(String file) {
		return file != null && FILE.matcher(file).matches();
	}

	private static void fetch(Job job, String file) throws IOException, InterruptedException {
		Path part = job.dir.resolve(file + ".part");
		get(job, job.base + file, MAX_BYTES, part);
		Files.move(part, job.dir.resolve(file), StandardCopyOption.REPLACE_EXISTING);
	}

	/** Downloads into {@code to}, or returns the bytes when it is null. */
	private static byte[] get(Job job, String url, long limit, Path to) throws IOException, InterruptedException {
		HttpRequest req = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofMinutes(5)).header("User-Agent", "MineHouse client").GET().build();
		HttpResponse<InputStream> res = client().send(req, HttpResponse.BodyHandlers.ofInputStream());
		if (!allowed(res.uri().toString())) {
			res.body().close();
			throw new IOException("redirected away to " + res.uri());
		}
		if (res.statusCode() != 200) {
			res.body().close();
			throw new IOException("HTTP " + res.statusCode() + " for " + url);
		}
		long length = res.headers().firstValueAsLong("Content-Length").orElse(-1);
		if (length > limit) {
			res.body().close();
			throw new IOException(url + " is too big: " + length);
		}
		if (to != null && length > 0) {
			// Each file adds its size as it starts; good enough for one bar over two files.
			job.total = (job.total < 0 ? 0 : job.total) + length;
		}
		try (InputStream in = res.body(); OutputStream out = to == null ? new java.io.ByteArrayOutputStream() : Files.newOutputStream(to)) {
			byte[] buf = new byte[64 * 1024];
			long read = 0;
			int n;
			while ((n = in.read(buf)) > 0) {
				read += n;
				if (read > limit) {
					throw new IOException(url + " is bigger than " + limit);
				}
				out.write(buf, 0, n);
				if (to != null) {
					job.done += n;
				}
			}
			return out instanceof java.io.ByteArrayOutputStream b ? b.toByteArray() : null;
		}
	}
}
