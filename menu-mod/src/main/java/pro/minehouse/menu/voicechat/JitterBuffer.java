package pro.minehouse.menu.voicechat;

import java.util.TreeMap;

/**
 * Orders one speaker's packets by their 16-bit sequence number and hands them out at playback
 * pace. Starts once {@link #START_FRAMES} are in (40 ms of slack for network jitter); a gap is
 * reported as a lost frame (the decoder conceals it); late packets are dropped.
 */
final class JitterBuffer {
	static final int START_FRAMES = 2;
	static final int MAX_FRAMES = 25;
	/** Lost in a row before we decide the speaker stopped. */
	static final int MAX_LOST = 5;

	/** Next frame to play: opus null = lost (conceal); {@code end} = last of the phrase. */
	record Frame(byte[] opus, boolean end) {
		static final Frame LOST = new Frame(null, false);
	}

	/** By sequence number unwrapped past 65535. */
	private final TreeMap<Long, Frame> frames = new TreeMap<>();
	private boolean started;
	private long last = -1;
	private boolean playing;
	private long next;
	private int lost;

	private long unwrap(int seq) {
		if (last < 0) {
			return seq;
		}
		return last + (short) (seq - (int) (last & 0xFFFF));
	}

	synchronized void put(int seq, byte[] opus, boolean end) {
		long s = unwrap(seq & 0xFFFF);
		if (last < 0 || s > last) {
			last = s;
		}
		if (playing && s < next) {
			return; // came too late
		}
		if (playing && s - next > MAX_FRAMES * 4L) {
			stop(); // a jump: new phrase whose previous end was lost
		}
		frames.put(s, new Frame(opus, end));
		if (!playing && (frames.size() >= START_FRAMES || end)) {
			playing = true;
			started = true;
			next = frames.firstKey();
			lost = 0;
		}
		while (frames.size() > MAX_FRAMES) {
			frames.pollFirstEntry();
			if (playing) {
				next = Math.max(next, frames.firstKey());
			}
		}
	}

	/** Null when there is nothing to play right now. */
	synchronized Frame poll() {
		if (!playing) {
			return null;
		}
		Frame f = frames.remove(next++);
		if (f == null) {
			if (++lost > MAX_LOST) {
				stop();
				return null;
			}
			return Frame.LOST;
		}
		lost = 0;
		if (f.end() && frames.isEmpty()) {
			stop();
		}
		return f;
	}

	synchronized boolean playing() {
		return playing;
	}

	synchronized boolean started() {
		return started;
	}

	private void stop() {
		playing = false;
		frames.clear();
		lost = 0;
	}
}
