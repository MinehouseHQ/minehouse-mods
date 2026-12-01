package pro.minehouse.menu.voicechat;

import java.util.TreeMap;

/**
 * Orders one speaker's packets by their 16-bit sequence number and hands them out at playback
 * pace. Starts once {@link #START_FRAMES} are in (60 ms of slack for network jitter).
 *
 * <p>A missing frame is not given up at once: {@link #poll} waits for it while the sound card
 * still has audio queued, and reports it lost only when playback would otherwise run dry. Then
 * the decoder rebuilds it from the next packet's FEC copy when that one is here, else conceals
 * it (01.12: the first version declared frames lost as soon as OpenAL had a free buffer, ahead
 * of their arrival, and dropped them when they came: choppy sound).
 */
final class JitterBuffer {
	static final int START_FRAMES = 3;
	static final int MAX_FRAMES = 25;
	/** Lost in a row before we decide the speaker stopped. */
	static final int MAX_LOST = 8;
	/** More buffered than this: the network caught up after a stall; skip ahead to keep latency low. */
	static final int TOO_DEEP = 12;

	/**
	 * Next frame to play. opus null = lost (conceal, or decode {@code fec} with FEC when not null);
	 * {@code end} = last of the phrase.
	 */
	record Frame(byte[] opus, byte[] fec, boolean end) {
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
		frames.put(s, new Frame(opus, null, end));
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

	/**
	 * The next frame, or null to wait.
	 *
	 * @param starving playback is about to run out: a frame that is still missing counts as lost
	 */
	synchronized Frame poll(boolean starving) {
		if (!playing) {
			return null;
		}

		if (frames.size() > TOO_DEEP && !frames.containsKey(next)) {
			next = frames.firstKey();
		} else if (frames.size() > TOO_DEEP) {
			frames.remove(next++); // drop one to shrink the delay a frame at a time
		}

		Frame f = frames.remove(next);
		if (f != null) {
			next++;
			lost = 0;
			if (f.end() && frames.isEmpty()) {
				stop();
			}
			return f;
		}

		if (!starving) {
			return null;
		}
		if (++lost > MAX_LOST) {
			stop();
			return null;
		}
		Frame after = frames.get(next + 1);
		next++;
		return new Frame(null, after == null ? null : after.opus(), false);
	}

	synchronized boolean playing() {
		return playing;
	}

	synchronized boolean started() {
		return started;
	}

	synchronized int depth() {
		return frames.size();
	}

	private void stop() {
		playing = false;
		frames.clear();
		lost = 0;
	}
}
