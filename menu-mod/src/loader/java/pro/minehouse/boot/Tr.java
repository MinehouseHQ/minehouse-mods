package pro.minehouse.boot;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/** The window's texts: Russian unless the game is set to another language (options.txt `lang:`). */
final class Tr {
	static final String LANG_PROPERTY = "minehouse.lang";

	private Tr() {
	}

	static String s(String ru, String en) {
		String code = System.getProperty(LANG_PROPERTY, "");
		return code.isEmpty() || code.toLowerCase(Locale.ROOT).startsWith("ru") ? ru : en;
	}

	/** `-Dminehouse.lang=<code>` for the window process, from the game dir's options.txt. */
	static String langArg(Path gameDir) {
		String code = "";
		try {
			for (String line : Files.readAllLines(gameDir.resolve("options.txt"), StandardCharsets.UTF_8)) {
				if (line.startsWith("lang:")) {
					code = line.substring(5).trim();
					break;
				}
			}
		} catch (Exception ignored) {
			// first start: no options yet
		}
		return "-D" + LANG_PROPERTY + "=" + code;
	}
}
