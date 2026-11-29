package pro.minehouse.menu.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class UiRangeTest {
	// A 6-hour track from 12:00 (as seconds), stretches of at least 5 min, a click makes 20 min.
	private static final long START = 1_800_000_000L - 1_800_000_000L % 3600;
	private static final long END = START + 6 * 3600;

	private static UiRange range(long from, long to) {
		return new UiRange(START, END, from, to, 300, 1200);
	}

	@Test
	void dragOnEmptyTrackDrawsANewStretch() {
		UiRange r = range(END - 600, END);
		r.press(0.25, 0.01);
		assertTrue(r.drag(0.5));
		assertFalse(r.release());
		assertEquals(START + 90 * 60, r.from);
		assertEquals(START + 180 * 60, r.to);
		assertTrue(r.changed());
		assertEquals(r.from + "-" + r.to, r.text());
	}

	@Test
	void dragBackwardsWorksToo() {
		UiRange r = range(END - 600, END);
		r.press(0.5, 0.01);
		r.drag(0.25);
		r.release();
		assertEquals(START + 90 * 60, r.from);
		assertEquals(START + 180 * 60, r.to);
	}

	@Test
	void clickPutsAStretchAroundThePoint() {
		UiRange r = range(END - 600, END);
		r.press(0.5, 0.01);
		assertTrue(r.release());
		assertEquals(START + 170 * 60, r.from);
		assertEquals(START + 190 * 60, r.to);
	}

	@Test
	void clickAtTheEndStaysInside() {
		UiRange r = range(START, START + 600);
		r.press(1.0, 0.01);
		r.release();
		assertEquals(END, r.to);
		assertEquals(END - 1200, r.from);
	}

	@Test
	void dragInsideMovesIt() {
		UiRange r = range(START + 60 * 60, START + 120 * 60);
		r.press(r.fraction(START + 90 * 60), 0.01);
		r.drag(r.fraction(START + 150 * 60));
		r.release();
		assertEquals(START + 120 * 60, r.from);
		assertEquals(START + 180 * 60, r.to);
		// It can't leave the track.
		r.press(r.fraction(START + 150 * 60), 0.01);
		r.drag(1.0);
		assertEquals(END, r.to);
		assertEquals(END - 3600, r.from);
	}

	@Test
	void edgesStretchButNotBelowTheShortest() {
		UiRange r = range(START + 60 * 60, START + 120 * 60);
		r.press(r.fraction(START + 120 * 60), 0.01);
		r.drag(r.fraction(START + 200 * 60));
		r.release();
		assertEquals(START + 200 * 60, r.to);
		r.press(r.fraction(START + 60 * 60), 0.01);
		r.drag(1.0);
		r.release();
		assertEquals(START + 195 * 60, r.from);
		assertEquals(START + 200 * 60, r.to);
	}

	@Test
	void snapsToMinutesAndKeepsWhatTheServerSent() {
		UiRange r = range(START + 30, START + 30);
		assertEquals(300, r.to - r.from);
		assertEquals(START + 30, r.serverFrom);
		assertEquals(START, r.timeAt(-1));
		assertEquals(END, r.timeAt(2));
		assertEquals(0, r.timeAt(0.1234) % 60);
	}
}
