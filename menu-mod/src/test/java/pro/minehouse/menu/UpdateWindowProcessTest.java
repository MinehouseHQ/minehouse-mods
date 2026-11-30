package pro.minehouse.menu;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The update window runs as its own process with only our classes on the classpath. Since the
 * English texts (Tr) it died there at once on Minecraft's missing classes, so no window ever showed
 * and every update fell back to «swap after exit, start the game again».
 */
class UpdateWindowProcessTest {
	@Test
	void startsWithoutMinecraft(@TempDir Path dir) throws Exception {
		Path job = dir.resolve("job.txt");
		Files.writeString(job, "1.0\t2.0\tnone\tmod\n", StandardCharsets.UTF_8);
		Path classes = Path.of(UpdateWindow.class.getProtectionDomain().getCodeSource().getLocation().toURI());
		String java = ProcessHandle.current().info().command().orElse("java");
		// Headless: the window can't open, so it stops right after building its texts.
		Process p = new ProcessBuilder(java, "-Djava.awt.headless=true", "-Dminehouse.lang=en_us", "-cp", classes.toString(),
			UpdateWindow.class.getName(), job.toString())
			.redirectErrorStream(true)
			.start();
		assertTrue(p.waitFor(60, TimeUnit.SECONDS));
		String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
		assertFalse(out.contains("NoClassDefFoundError"), out);
		assertTrue(out.contains("HeadlessException"), out);
	}

	@Test
	void languageCodes() {
		assertTrue(Tr.isRussian("ru_ru"));
		assertTrue(Tr.isRussian(""));
		assertFalse(Tr.isRussian("en_us"));
	}
}
