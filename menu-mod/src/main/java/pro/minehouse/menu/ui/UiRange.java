package pro.minehouse.menu.ui;

/**
 * The picked stretch of a timeline (node "timeline"): times in epoch seconds between start and
 * end, snapped to whole minutes. A drag on empty track draws a new stretch, a drag inside the
 * stretch moves it, a drag on its edge stretches it; a click without a drag puts a stretch of
 * {@link #click} seconds around that point. No Minecraft classes, so it is unit tested.
 */
final class UiRange {
	private static final long MINUTE = 60;

	final long start;
	final long end;
	/** What the server sent last: a different one moves the stretch there. */
	final long serverFrom;
	final long serverTo;
	/** The shortest stretch, and the one a click makes. */
	final long min;
	final long click;
	long from;
	long to;

	private enum Mode { NONE, NEW, MOVE, LEFT, RIGHT }

	private Mode mode = Mode.NONE;
	private long anchor;
	private long grab;
	private boolean moved;

	UiRange(long start, long end, long from, long to, long min, long click) {
		this.start = Math.min(start, end);
		this.end = Math.max(start, end);
		this.min = Math.max(MINUTE, Math.min(min, this.end - this.start));
		this.click = Math.max(this.min, Math.min(click, this.end - this.start));
		this.serverFrom = from;
		this.serverTo = to;
		set(from, to);
	}

	/** Where t is along the track, 0..1. */
	double fraction(long t) {
		return end > start ? (double) (Math.max(start, Math.min(end, t)) - start) / (end - start) : 0;
	}

	/** The time at a place along the track (0..1), on a whole minute, within the track. */
	long timeAt(double f) {
		long t = start + Math.round(Math.max(0, Math.min(1, f)) * (end - start));
		t = Math.round(t / (double) MINUTE) * MINUTE;
		return Math.max(start, Math.min(end, t));
	}

	/** Puts the stretch at [a, b] (either order), at least {@link #min} long, inside the track. */
	void set(long a, long b) {
		long lo = Math.min(a, b);
		long hi = Math.max(a, b);
		if (hi - lo < min) {
			long mid = (lo + hi) / 2;
			lo = mid - min / 2;
			hi = lo + min;
		}
		if (lo < start) {
			hi += start - lo;
			lo = start;
		}
		if (hi > end) {
			lo -= hi - end;
			hi = end;
		}
		from = Math.max(start, lo);
		to = Math.min(end, hi);
	}

	/**
	 * The mouse went down at {@code f} (0..1); {@code edge} is how close (as a fraction of the track)
	 * counts as on an edge of the stretch.
	 */
	void press(double f, double edge) {
		long t = timeAt(f);
		double ff = fraction(from);
		double ft = fraction(to);
		moved = false;
		anchor = t;
		if (Math.abs(f - ff) <= edge && f <= ft) {
			mode = Mode.LEFT;
		} else if (Math.abs(f - ft) <= edge) {
			mode = Mode.RIGHT;
		} else if (f > ff && f < ft) {
			mode = Mode.MOVE;
			grab = t - from;
		} else {
			mode = Mode.NEW;
		}
	}

	/** The mouse moved to {@code f} while held; true if the stretch changed. */
	boolean drag(double f) {
		long t = timeAt(f);
		if (t != anchor) moved = true;
		if (!moved) return false;
		long was0 = from;
		long was1 = to;
		switch (mode) {
			case NEW -> set(anchor, t);
			case MOVE -> {
				long len = to - from;
				long lo = Math.max(start, Math.min(end - len, t - grab));
				from = lo;
				to = lo + len;
			}
			case LEFT -> set(Math.min(t, to - min), to);
			case RIGHT -> set(from, Math.max(t, from + min));
			default -> {
			}
		}
		return from != was0 || to != was1;
	}

	/** The mouse went up; true if it was a click on the track (a stretch was put around it). */
	boolean release() {
		Mode m = mode;
		mode = Mode.NONE;
		if (m == Mode.NEW && !moved) {
			set(anchor - click / 2, anchor - click / 2 + click);
			return true;
		}
		return false;
	}

	boolean dragging() {
		return mode != Mode.NONE;
	}

	boolean changed() {
		return from != serverFrom || to != serverTo;
	}

	/** As sent in the click's inputs: "from-to" in epoch seconds. */
	String text() {
		return from + "-" + to;
	}
}
