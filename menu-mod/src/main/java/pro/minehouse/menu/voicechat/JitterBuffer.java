package pro.minehouse.menu.voicechat;

import java.util.TreeMap;

/**
 * Orders one speaker's packets by their 16-bit sequence number and hands them out at playback
 * pace.
 *
 * <p>How much it holds back adapts to the speaker's route (like WebRTC's NetEQ): every packet's
 * arrival is compared with when it should have come (20 ms after the one before); the worst
 * lateness of the last few seconds decides how many frames to gather before playing, from
 * {@link #MIN_FRAMES} (60 ms) on a clean route up to {@link #MAX_TARGET} (240 ms) on one that
 * delivers in bursts. 01.12: a fixed 60 ms ran dry for a player whose packets came in clumps,
 * and he sounded choppy to everyone while Discord coped.
 *
 * <p>A missing frame is not given up at once: {@link #poll} waits for it while the sound card
 * still has audio queued, and reports it lost only when playback would otherwise run dry. Then
 * the decoder rebuilds it from the next packet's FEC copy when that one is here, else conceals
 * it. When nothing at all is here after two concealed frames, the network stalled rather than
 * lost a packet: playback pauses and gathers again instead of concealing what is still coming.
 */
final class JitterBuffer {
	static final int MIN_FRAMES = 3;
	static final int MAX_TARGET = 12;
	static final int MAX_FRAMES = 50;
	/** Lost in a row before we decide the speaker stopped. */
	static final int MAX_LOST = 8;
	/** More buffered than the target by this: the network caught up after a stall; skip ahead. */
	static final int SLACK = 6;
	/** How fast the remembered worst lateness fades, per packet (half in about 7 s). */
	static final double FADE = 0.998;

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
	/** After a stall, frames before this were concealed already. */
	private long floor = Long.MIN_VALUE;
	private int lost;
	/** Arrival time of sequence 0 if every packet came on time; ms. */
	private double base = Double.NaN;
	/** Recent worst lateness, ms. */
	private double spread;
	private double lastArrival = Double.NaN;
	/** For the report, since the last {@link #drain}. */
	private int received, late, concealed, fec, stalls;
	private boolean lastWasEnd;

	private long unwrap(int seq) {
		if (last < 0) {
			return seq;
		}
		return last + (short) (seq - (int) (last & 0xFFFF));
	}

	synchronized void put(int seq, byte[] opus, boolean end) {
		put(seq, opus, end, System.nanoTime() / 1e6);
	}

	synchronized void put(int seq, byte[] opus, boolean end, double now) {
		long s = unwrap(seq & 0xFFFF);
		if (last >= 0 && Math.abs(s - last) > MAX_FRAMES * 4L) {
			stop(); // a jump: the speaker reconnected, or a long silence lost its end marker
			floor = Long.MIN_VALUE;
			base = Double.NaN;
		}
		if (last < 0 || s > last) {
			last = s;
		}
		arrived(s, now, end);
		received++;
		if ((playing && s < next) || s < floor) {
			late++;
			return; // came too late
		}
		frames.put(s, new Frame(opus, null, end));
		if (!playing && (frames.size() >= target() || end)) {
			playing = true;
			started = true;
			next = Math.max(frames.firstKey(), floor);
			lost = 0;
		}
		while (frames.size() > MAX_FRAMES) {
			frames.pollFirstEntry();
			if (playing) {
				next = Math.max(next, frames.firstKey());
			}
		}
	}

	private void arrived(long s, double now, boolean end) {
		// A new phrase after silence: its first packet sets the pace again.
		if (lastWasEnd || !(now - lastArrival < 1000)) {
			base = Double.NaN;
		}
		lastArrival = now;
		lastWasEnd = end;
		double due = base + s * 20.0;
		if (Double.isNaN(base) || now < due) {
			base = now - s * 20.0; // the earliest packet sets the pace
			due = now;
		}
		spread = Math.max(now - due, spread * FADE);
	}

	/** Frames to gather before playing: enough to ride out the recent worst lateness. */
	synchronized int target() {
		int t = (int) Math.ceil(spread / 20.0) + 2;
		return Math.max(MIN_FRAMES, Math.min(MAX_TARGET, t));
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

		int tooDeep = target() + SLACK;
		if (frames.size() > tooDeep && !frames.containsKey(next)) {
			next = frames.firstKey();
		} else if (frames.size() > tooDeep) {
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
		if (frames.isEmpty() && lost >= 2) {
			// Nothing on the way here at all: a stall. Wait and gather again, keep the place.
			playing = false;
			floor = next;
			lost = 0;
			stalls++;
			return null;
		}
		if (++lost > MAX_LOST) {
			stop();
			return null;
		}
		Frame after = frames.get(next + 1);
		next++;
		if (after == null) {
			concealed++;
		} else {
			fec++;
		}
		return new Frame(null, after == null ? null : after.opus(), false);
	}

	synchronized boolean playing() {
		return playing;
	}

	synchronized boolean started() {
		return started;
	}

	/** Null when nothing came since the last call. */
	synchronized String drain() {
		String out = received == 0 ? null : String.format(java.util.Locale.ROOT,
				"rx %d, late %d, concealed %d, fec %d, stalls %d, buffer %d fr (spread %.0f ms)",
				received, late, concealed, fec, stalls, target(), spread);
		received = late = concealed = fec = stalls = 0;
		return out;
	}

	synchronized double spread() {
		return spread;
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
