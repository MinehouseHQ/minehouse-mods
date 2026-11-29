package pro.minehouse.menu.ui;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Suggestions under a text field (node "input" with "suggest": a list of words, e.g. nicknames):
 * the ones starting with what is typed first, then the ones that only contain it, in the server's
 * order; nothing for an empty field, and never what is already typed. No Minecraft
 * classes, so it is unit tested.
 */
final class UiSuggest {
	private UiSuggest() {
	}

	static List<String> match(List<String> all, String typed, int max) {
		List<String> out = new ArrayList<>();
		String q = typed == null ? "" : typed.strip().toLowerCase(Locale.ROOT);
		if (q.isEmpty() || all == null) return out;
		List<String> inside = new ArrayList<>();
		for (String s : all) {
			String l = s.toLowerCase(Locale.ROOT);
			if (l.equals(q)) continue;
			if (l.startsWith(q)) {
				if (out.size() < max) out.add(s);
			} else if (inside.size() < max && l.contains(q)) {
				inside.add(s);
			}
		}
		for (String s : inside) {
			if (out.size() >= max) break;
			out.add(s);
		}
		return out;
	}
}
