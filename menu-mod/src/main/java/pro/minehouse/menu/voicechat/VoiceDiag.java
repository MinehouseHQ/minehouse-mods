package pro.minehouse.menu.voicechat;

import java.util.Locale;

/**
 * What the microphone and the playback saw over the last few seconds, sent to the server every
 * {@link #EVERY_MS} as a REPORT for {@code /voice stats}: so "voice lags" can be traced to the
 * speaker's capture, the route to the listener, or the listener's sound card (01.12).
 */
final class VoiceDiag {
	static final long EVERY_MS = 10_000;

	private VoiceDiag() {
	}

	/** Microphone side, written by its thread. */
	static final class Capture {
		private long samples;
		private long since = System.nanoTime();
		private int maxBacklog;
		private int overruns;
		private long maxGapNs;
		private long lastReadNs;
		private int frames;

		synchronized void read(int backlog, int capacity, boolean sent) {
			long now = System.nanoTime();
			samples += VoiceWire.FRAME_SAMPLES;
			maxBacklog = Math.max(maxBacklog, backlog);
			if (backlog >= capacity) {
				overruns++;
			}
			if (lastReadNs != 0) {
				maxGapNs = Math.max(maxGapNs, now - lastReadNs);
			}
			lastReadNs = now;
			if (sent) {
				frames++;
			}
		}

		/** Null when the microphone sent nothing since the last call. */
		synchronized String drain() {
			long now = System.nanoTime();
			String out = null;
			if (frames > 0) {
				double rate = samples * 1e9 / Math.max(1, now - since);
				out = String.format(Locale.ROOT, "mic %d fr, %.0f Hz, backlog<=%d ms, overruns %d, read gap<=%d ms",
						frames, rate, maxBacklog * 1000 / VoiceWire.SAMPLE_RATE, overruns, maxGapNs / 1_000_000);
			}
			samples = 0;
			since = now;
			maxBacklog = 0;
			overruns = 0;
			maxGapNs = 0;
			frames = 0;
			return out;
		}
	}

	static final Capture CAPTURE = new Capture();
}
