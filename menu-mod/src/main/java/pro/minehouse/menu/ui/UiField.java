package pro.minehouse.menu.ui;

import java.util.function.ToIntFunction;

/**
 * What is typed into one text field of a server window (node "input"): the text, the caret and how
 * far the text is scrolled in its box. No Minecraft classes, so it is unit tested.
 */
final class UiField {
	/** The value the server sent last: a different one replaces what was typed. */
	final String server;
	String text;
	int cursor;
	/** The first character shown in the box. */
	int scroll;
	int max;
	final boolean digits;
	/** Several lines: Enter breaks the line (Ctrl+Enter sends), long lines wrap. */
	final boolean multiline;
	/** Multiline: the first wrapped line shown in the box. */
	int topLine;

	/** The longest text a field takes (the server cuts at the same). */
	static final int MAX = 2000;

	UiField(String value, int max, boolean digits) {
		this(value, max, digits, false);
	}

	UiField(String value, int max, boolean digits, boolean multiline) {
		this.max = Math.max(1, Math.min(MAX, max));
		this.digits = digits;
		this.multiline = multiline && !digits;
		this.server = value;
		this.text = "";
		put(value == null ? "" : value);
		this.cursor = text.length();
		this.anchor = cursor;
		this.changeSent = text;
		this.changeSeen = text;
	}

	/**
	 * The other end of the selection: the selected text is between it and the caret, nothing is
	 * selected while they are the same.
	 */
	int anchor;

	/**
	 * Inputs with a "change" click (live search, Тимур 01.12): the text last sent with it and the
	 * moment the text last changed; sent once it has stood still for a moment.
	 */
	String changeSent;
	String changeSeen;
	long changedAt;

	/** One step back for Ctrl+Z / Ctrl+Y. */
	private record State(String text, int cursor, int anchor) {}

	private static final int HISTORY = 100;
	private final java.util.ArrayDeque<State> undo = new java.util.ArrayDeque<>();
	private final java.util.ArrayDeque<State> redo = new java.util.ArrayDeque<>();
	/** Letters typed one after another go back with one Ctrl+Z: where the last one ended, -1 if it wasn't typing. */
	private int typedTo = -1;

	boolean hasSelection() {
		return anchor != cursor;
	}

	int selStart() {
		return Math.min(anchor, cursor);
	}

	int selEnd() {
		return Math.max(anchor, cursor);
	}

	String selected() {
		return text.substring(selStart(), selEnd());
	}

	void selectAll() {
		anchor = 0;
		cursor = text.length();
		typedTo = -1;
	}

	/** Puts text in at the caret (over the selection): line breaks and, for digits, everything but digits (and a leading minus) left out; cut at max. */
	void insert(String s) {
		if (s == null) return;
		boolean typing = s.codePointCount(0, s.length()) == 1 && !hasSelection();
		State before = state();
		removeSelection();
		put(s);
		if (!changed(before)) return;
		// A run of letters typed in a row is one step back; a space ends the run.
		if (!(typing && typedTo == before.cursor())) remember(before);
		typedTo = typing && !s.isBlank() ? cursor : -1;
	}

	/** Pasted text: in a field of one line, line breaks become spaces instead of being left out. */
	void paste(String s) {
		if (s == null) return;
		if (!multiline) s = s.replace("\r\n", " ").replace('\r', ' ').replace('\n', ' ').replace('\t', ' ');
		State before = state();
		removeSelection();
		put(s);
		if (changed(before)) remember(before);
		typedTo = -1;
	}

	private void put(String s) {
		StringBuilder add = new StringBuilder();
		if (multiline) s = s.replace("\r\n", "\n").replace('\r', '\n').replace('\t', ' ');
		s.codePoints().forEach(c -> {
			if (c == '\n' && multiline) {
				add.append('\n');
				return;
			}
			if (c == '\n' || c == '\r' || c == '\t' || c < 32 || c == 127) return;
			if (digits && !Character.isDigit(c) && !(c == '-' && cursor == 0 && add.isEmpty() && !text.startsWith("-"))) return;
			add.appendCodePoint(c);
		});
		int room = max - text.length();
		if (room <= 0 || add.isEmpty()) {
			anchor = cursor;
			return;
		}
		String in = add.length() > room ? add.substring(0, room) : add.toString();
		if (Character.isHighSurrogate(in.charAt(in.length() - 1))) in = in.substring(0, in.length() - 1);
		text = text.substring(0, cursor) + in + text.substring(cursor);
		cursor += in.length();
		anchor = cursor;
	}

	void clear() {
		text = "";
		cursor = 0;
		anchor = 0;
		scroll = 0;
		typedTo = -1;
	}

	/** Ctrl+X: the selected text is taken out and returned ("" if nothing is selected). */
	String cut() {
		if (!hasSelection()) return "";
		String out = selected();
		State before = state();
		removeSelection();
		remember(before);
		typedTo = -1;
		return out;
	}

	void backspace(boolean word) {
		edit(() -> {
			if (removeSelection()) return;
			int from = word ? wordLeft() : prev(cursor);
			text = text.substring(0, from) + text.substring(cursor);
			cursor = anchor = from;
		});
	}

	void delete(boolean word) {
		edit(() -> {
			if (removeSelection()) return;
			int to = word ? wordRight() : next(cursor);
			text = text.substring(0, cursor) + text.substring(to);
			anchor = cursor;
		});
	}

	/** Cmd+Backspace on a Mac: everything from the start of the line to the caret. */
	void backspaceLine() {
		edit(() -> {
			if (removeSelection()) return;
			int from = text.lastIndexOf('\n', cursor - 1) + 1;
			text = text.substring(0, from) + text.substring(cursor);
			cursor = anchor = from;
		});
	}

	/** Cmd+Delete on a Mac: from the caret to the end of the line. */
	void deleteLine() {
		edit(() -> {
			if (removeSelection()) return;
			int to = text.indexOf('\n', cursor);
			if (to < 0) to = text.length();
			text = text.substring(0, cursor) + text.substring(to);
			anchor = cursor;
		});
	}

	boolean undo() {
		if (undo.isEmpty()) return false;
		redo.push(state());
		restore(undo.pop());
		return true;
	}

	boolean redo() {
		if (redo.isEmpty()) return false;
		undo.push(state());
		restore(redo.pop());
		return true;
	}

	private void edit(Runnable change) {
		State before = state();
		change.run();
		if (changed(before)) remember(before);
		typedTo = -1;
	}

	private boolean removeSelection() {
		if (!hasSelection()) return false;
		int a = selStart();
		text = text.substring(0, a) + text.substring(selEnd());
		cursor = anchor = a;
		return true;
	}

	private State state() {
		return new State(text, cursor, anchor);
	}

	private boolean changed(State before) {
		return !text.equals(before.text());
	}

	private void remember(State before) {
		undo.push(before);
		while (undo.size() > HISTORY) undo.removeLast();
		redo.clear();
	}

	private void restore(State s) {
		text = s.text();
		cursor = Math.min(s.cursor(), text.length());
		anchor = Math.min(s.anchor(), text.length());
		typedTo = -1;
	}

	/** The caret goes to {@code to}; with Shift the selection grows from where it was, without it goes away. */
	void moveTo(int to, boolean select) {
		cursor = Math.max(0, Math.min(to, text.length()));
		if (!select) anchor = cursor;
		typedTo = -1;
	}

	void left(boolean word) {
		left(word, false);
	}

	void left(boolean word, boolean select) {
		// Left with something selected (no Shift) goes to its start, as everywhere.
		if (!select && hasSelection()) moveTo(selStart(), false);
		else moveTo(word ? wordLeft() : prev(cursor), select);
	}

	void right(boolean word) {
		right(word, false);
	}

	void right(boolean word, boolean select) {
		if (!select && hasSelection()) moveTo(selEnd(), false);
		else moveTo(word ? wordRight() : next(cursor), select);
	}

	void home() {
		moveTo(0, false);
	}

	void home(boolean select) {
		moveTo(0, select);
	}

	void end() {
		moveTo(text.length(), false);
	}

	void end(boolean select) {
		moveTo(text.length(), select);
	}

	/** Double click: the word under the caret (or the run of spaces) is selected. */
	void selectWord() {
		int a = cursor;
		int b = cursor;
		boolean space = cursor < text.length() ? Character.isWhitespace(text.charAt(cursor))
				: cursor > 0 && Character.isWhitespace(text.charAt(cursor - 1));
		while (a > 0 && Character.isWhitespace(text.charAt(a - 1)) == space && text.charAt(a - 1) != '\n') a--;
		while (b < text.length() && Character.isWhitespace(text.charAt(b)) == space && text.charAt(b) != '\n') b++;
		anchor = a;
		cursor = b;
		typedTo = -1;
	}

	private int prev(int i) {
		return i <= 0 ? 0 : Character.isLowSurrogate(text.charAt(i - 1)) && i >= 2 ? i - 2 : i - 1;
	}

	private int next(int i) {
		return i >= text.length() ? text.length() : Character.isHighSurrogate(text.charAt(i)) && i + 2 <= text.length() ? i + 2 : i + 1;
	}

	private int wordLeft() {
		int i = cursor;
		while (i > 0 && Character.isWhitespace(text.charAt(i - 1))) i--;
		while (i > 0 && !Character.isWhitespace(text.charAt(i - 1))) i--;
		return i;
	}

	private int wordRight() {
		int i = cursor;
		while (i < text.length() && Character.isWhitespace(text.charAt(i))) i++;
		while (i < text.length() && !Character.isWhitespace(text.charAt(i))) i++;
		return i;
	}

	// ------------------------------------------------------------------ several lines

	/**
	 * The text broken into lines that fit {@code room} pixels: [start, end) of each, at line breaks
	 * and, when a line is too long, after its last space (or anywhere if a word alone is too long).
	 * The break itself (newline or space) belongs to no line.
	 */
	java.util.List<int[]> wrap(int room, ToIntFunction<String> width) {
		java.util.List<int[]> out = new java.util.ArrayList<>();
		int s = 0;
		int n = text.length();
		while (true) {
			int hard = text.indexOf('\n', s);
			int lineEnd = hard < 0 ? n : hard;
			int start = s;
			while (true) {
				int end = start;
				while (end < lineEnd && width.applyAsInt(text.substring(start, next(end))) <= room) end = next(end);
				if (end >= lineEnd) {
					out.add(new int[] {start, lineEnd});
					break;
				}
				int space = text.lastIndexOf(' ', end);
				if (space > start) {
					out.add(new int[] {start, space});
					start = space + 1;
				} else {
					if (end == start) end = next(start);
					out.add(new int[] {start, end});
					start = end;
				}
			}
			if (hard < 0) break;
			s = hard + 1;
		}
		return out;
	}

	/** The line the caret is on. */
	static int lineOf(java.util.List<int[]> lines, int cursor) {
		for (int i = 0; i < lines.size(); i++) {
			if (cursor <= lines.get(i)[1]) return i;
		}
		return lines.size() - 1;
	}

	/** Up (-1) or down (+1) a line, keeping as near the same x as there is. */
	void vertical(int dir, java.util.List<int[]> lines, ToIntFunction<String> width) {
		vertical(dir, lines, width, false);
	}

	void vertical(int dir, java.util.List<int[]> lines, ToIntFunction<String> width, boolean select) {
		int line = lineOf(lines, cursor);
		int target = line + dir;
		if (target < 0) {
			moveTo(0, select);
			return;
		}
		if (target >= lines.size()) {
			moveTo(text.length(), select);
			return;
		}
		int[] from = lines.get(line);
		int x = width.applyAsInt(text.substring(from[0], Math.max(from[0], Math.min(cursor, from[1]))));
		moveTo(nearest(lines.get(target), x, width), select);
	}

	/** Home / End in a field of several lines: the start or end of the caret's (wrapped) line. */
	void lineHome(java.util.List<int[]> lines, boolean select) {
		moveTo(lines.get(lineOf(lines, cursor))[0], select);
	}

	void lineEnd(java.util.List<int[]> lines, boolean select) {
		moveTo(lines.get(lineOf(lines, cursor))[1], select);
	}

	/** A click in line {@code line} (counted in the whole text), {@code dx} pixels from its start. */
	void clickAt(java.util.List<int[]> lines, int line, double dx, ToIntFunction<String> width) {
		clickAt(lines, line, dx, width, false);
	}

	/** The same with Shift held or the mouse dragged: the selection runs from where it started to here. */
	void clickAt(java.util.List<int[]> lines, int line, double dx, ToIntFunction<String> width, boolean select) {
		if (line < 0) {
			moveTo(0, select);
			return;
		}
		if (line >= lines.size()) {
			moveTo(text.length(), select);
			return;
		}
		moveTo(nearest(lines.get(line), dx, width), select);
	}

	private int nearest(int[] range, double x, ToIntFunction<String> width) {
		int best = range[0];
		double bestD = Double.MAX_VALUE;
		for (int i = range[0]; i <= range[1]; i = i == range[1] ? i + 1 : next(i)) {
			int at = Math.min(i, range[1]);
			double d = Math.abs(width.applyAsInt(text.substring(range[0], at)) - x);
			if (d < bestD) {
				bestD = d;
				best = at;
			}
		}
		return best;
	}

	/** Scrolls so the caret's line is among the {@code rows} shown. */
	void scrollLinesTo(java.util.List<int[]> lines, int rows) {
		int line = lineOf(lines, cursor);
		if (line < topLine) topLine = line;
		if (line >= topLine + rows) topLine = line - rows + 1;
		topLine = Math.max(0, Math.min(topLine, Math.max(0, lines.size() - rows)));
	}

	/** Moves the scroll so the caret is inside a box {@code room} pixels wide. */
	void scrollTo(int room, ToIntFunction<String> width) {
		cursor = Math.max(0, Math.min(cursor, text.length()));
		anchor = Math.max(0, Math.min(anchor, text.length()));
		scroll = Math.max(0, Math.min(scroll, cursor));
		while (scroll < cursor && width.applyAsInt(text.substring(scroll, cursor)) > room - 1) scroll = next(scroll);
	}

	/** A click {@code dx} pixels from the start of the shown text: the caret goes to the nearest gap. */
	void clickAt(double dx, ToIntFunction<String> width) {
		clickAt(dx, width, false);
	}

	void clickAt(double dx, ToIntFunction<String> width, boolean select) {
		// Dragged out of the box on the left: one step further, so the text scrolls under the mouse.
		if (dx < 0 && scroll > 0) {
			moveTo(prev(scroll), select);
			return;
		}
		int best = scroll;
		double bestD = Double.MAX_VALUE;
		for (int i = scroll; i <= text.length(); i = i == text.length() ? i + 1 : next(i)) {
			double d = Math.abs(width.applyAsInt(text.substring(scroll, Math.min(i, text.length()))) - dx);
			if (d < bestD) {
				bestD = d;
				best = Math.min(i, text.length());
			}
		}
		moveTo(best, select);
	}
}
