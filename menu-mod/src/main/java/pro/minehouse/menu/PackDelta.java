package pro.minehouse.menu;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Map;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * Rebuilds a new server pack from an old one plus a small delta (MineHouse Ambient
 * {@code PackDelta} on the server): the delta carries only the files that changed and a listing of
 * every file of the new pack with its CRC-32 and size. Files missing from the delta come from the
 * old pack; every file written is checked against the listing, so a wrong base or a broken delta
 * fails instead of producing a half-right pack.
 *
 * <p>The result has the same files as the server's pack but not the same zip bytes, so it is kept
 * under the server's SHA-1 name ({@link ServerPack#file}) and matched by that name, not rehashed.
 */
final class PackDelta {
	static final String INDEX = "minehouse-delta.json";
	static final int FORMAT = 1;

	private PackDelta() {
	}

	/** Writes the new pack to {@code out}; throws if anything does not add up. */
	static void apply(Path base, String baseSha1, Path delta, String targetSha1, Path out) throws IOException {
		Path tmp = out.resolveSibling(out.getFileName() + ".rebuild");
		try (ZipFile old = new ZipFile(base.toFile()); ZipFile add = new ZipFile(delta.toFile())) {
			ZipEntry indexEntry = add.getEntry(INDEX);
			if (indexEntry == null) {
				throw new IOException("delta has no " + INDEX);
			}
			JsonObject index;
			try (InputStream in = add.getInputStream(indexEntry)) {
				index = JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
			}
			if (index.get("format").getAsInt() != FORMAT
				|| !baseSha1.equals(index.get("base").getAsString())
				|| !targetSha1.equals(index.get("target").getAsString())) {
				throw new IOException("delta is for another pair of packs: " + index.get("base") + " -> " + index.get("target"));
			}
			JsonObject entries = index.getAsJsonObject("entries");
			try (OutputStream raw = Files.newOutputStream(tmp); ZipOutputStream zip = new ZipOutputStream(raw)) {
				for (Map.Entry<String, JsonElement> e : entries.entrySet()) {
					String name = e.getKey();
					if (name.equals(INDEX)) {
						continue;
					}
					JsonArray want = e.getValue().getAsJsonArray();
					long crc = want.get(0).getAsLong();
					long size = want.get(1).getAsLong();
					ZipEntry from = add.getEntry(name);
					ZipFile source = add;
					if (from == null) {
						from = old.getEntry(name);
						source = old;
					}
					if (from == null) {
						throw new IOException(name + " is neither in the delta nor in the old pack");
					}
					zip.putNextEntry(new ZipEntry(name));
					CRC32 check = new CRC32();
					long written = 0;
					try (InputStream in = source.getInputStream(from)) {
						byte[] buf = new byte[1 << 16];
						for (int n; (n = in.read(buf)) > 0; ) {
							zip.write(buf, 0, n);
							check.update(buf, 0, n);
							written += n;
						}
					}
					zip.closeEntry();
					if (check.getValue() != crc || written != size) {
						throw new IOException(name + " does not match the new pack");
					}
				}
			}
			Files.move(tmp, out, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
		} finally {
			Files.deleteIfExists(tmp);
		}
	}
}
