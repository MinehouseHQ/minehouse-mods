package pro.minehouse.boot;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import net.fabricmc.api.EnvType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BootTest {
	@Test
	void readsTheClientEntry() {
		String m = "{\"minecraft\":\"26.3\",\"client\":{\"version\":\"1.80.2\",\"url\":\"https://x/c.jar\",\"sha512\":\"ab\",\"size\":5}}";
		assertEquals(new Boot.Remote("1.80.2", "https://x/c.jar", "ab", 5), Boot.parseRemote(m, "26.3.1"));
		assertNull(Boot.parseRemote(m, "26.4"));
		assertNull(Boot.parseRemote("{\"minecraft\":\"26.3\"}", "26.3"));
		assertThrows(IllegalArgumentException.class, () -> Boot.parseRemote(
			"{\"client\":{\"version\":\"../../x\",\"url\":\"u\",\"sha512\":\"s\",\"size\":1}}", "26.3"));
	}

	@Test
	void describesTheModWithItsLoader() {
		assertEquals("Мод.\n\nЗагрузчик 2.0.1: ставит последнюю версию мода перед запуском игры (папка minehouse/client).",
			Boot.describe("Мод.", "2.0.1"));
		assertTrue(Boot.describe("", "2.0.1").startsWith("Загрузчик 2.0.1"));
	}

	@Test
	void picksTheNewestCachedJar(@TempDir Path dir) throws Exception {
		assertNull(Boot.newestCached(dir));
		for (String v : List.of("1.79.10", "1.80.2", "1.80.10", "1.9.0")) {
			Files.writeString(dir.resolve("minehouse-client-" + v + ".jar"), v);
		}
		Files.writeString(dir.resolve("minehouse-client-1.99.0.jar.mhnew-12"), "partial");
		assertEquals("minehouse-client-1.80.10.jar", Boot.newestCached(dir).getFileName().toString());
	}

	/** The real mod's fabric.mod.json: everything in it must be something the loader can run. */
	@Test
	void theModFitsTheLoader() throws Exception {
		JsonObject meta;
		try (InputStream in = Files.newInputStream(Path.of("src/main/resources/fabric.mod.json"))) {
			meta = JsonParser.parseString(new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
		}
		Boot.check(meta);
		assertTrue(Boot.mixinConfigs(meta, EnvType.CLIENT).contains("minehouse-menu.mixins.json"));
		meta.getAsJsonObject("entrypoints").getAsJsonArray("client").forEach(Boot::entrypointName);
	}

	@Test
	void refusesWhatItCantApply() {
		assertThrows(IllegalArgumentException.class, () -> Boot.check(JsonParser.parseString(
			"{\"id\":\"minehouse-client\",\"accessWidener\":\"x.accesswidener\"}").getAsJsonObject()));
		assertThrows(IllegalArgumentException.class, () -> Boot.check(JsonParser.parseString(
			"{\"id\":\"minehouse-client\",\"entrypoints\":{\"modmenu\":[\"x\"]}}").getAsJsonObject()));
		assertThrows(IllegalArgumentException.class, () -> Boot.check(JsonParser.parseString("{\"id\":\"other\"}").getAsJsonObject()));
	}

	@Test
	void mixinsBySide() {
		JsonObject meta = JsonParser.parseString(
			"{\"mixins\":[\"a.json\",{\"config\":\"b.json\",\"environment\":\"client\"},{\"config\":\"c.json\",\"environment\":\"server\"}]}")
			.getAsJsonObject();
		assertEquals(List.of("a.json", "b.json"), Boot.mixinConfigs(meta, EnvType.CLIENT));
	}
}
