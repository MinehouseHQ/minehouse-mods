package pro.minehouse.menu;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

import net.minecraft.client.Minecraft;

/**
 * Our screens' texts in the game's language: Russian when the client is set to Russian,
 * English otherwise. Asked each time a text is built, so switching the language takes effect
 * on the next frame or screen.
 *
 * Also used by the update window ({@link UpdateWindow}) and the update helper
 * ({@link UpdateApplier}), separate processes with only our jar on the classpath: there
 * Minecraft's classes don't exist, and the language comes from the system property
 * {@value #LANG_PROPERTY} (the game's options.txt, passed by {@link #langArg}).
 */
public final class Tr {
	private Tr() {
	}

	static final String LANG_PROPERTY = "minehouse.lang";

	/** Null: we run in the game; else the language of a process without Minecraft (see the class comment). */
	private static volatile String outside;

	/** True when the game's language is Russian (or not known yet, as on the first frames). */
	public static boolean russian() {
		String lang = outside;
		if (lang == null) {
			try {
				Minecraft mc = Minecraft.getInstance();
				if (mc == null || mc.options == null) {
					return true;
				}
				return isRussian(mc.options.languageCode);
			} catch (LinkageError e) {
				// No Minecraft in this process: the update window or helper.
				lang = System.getProperty(LANG_PROPERTY, "");
				outside = lang;
			}
		}
		return isRussian(lang);
	}

	/** Unknown counts as Russian, like the first frames of the game. */
	static boolean isRussian(String code) {
		return code == null || code.isEmpty() || code.toLowerCase(Locale.ROOT).startsWith("ru");
	}

	/**
	 * `-Dminehouse.lang=<code>` for a process we start: the game's language, from options.txt
	 * in the game dir (before Minecraft has loaded it), else the running game's.
	 */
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
			// no options.txt yet (first start): the game starts in the system language
		}
		if (code.isEmpty()) {
			try {
				code = russian() ? "ru_ru" : "en_us";
			} catch (Throwable ignored) {
				// keep it unknown
			}
		}
		return "-D" + LANG_PROPERTY + "=" + code;
	}

	/** The Russian or the English text, by the game's language. */
	public static String s(String ru, String en) {
		return russian() ? ru : en;
	}
}
