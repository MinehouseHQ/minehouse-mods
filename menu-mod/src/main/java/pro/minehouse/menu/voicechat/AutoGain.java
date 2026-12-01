package pro.minehouse.menu.voicechat;

/**
 * Evens out the microphone (01.12, Timur: "players are very quiet"): brings speech to about
 * -18 dBFS RMS with up to +18 dB of gain, turns loud voices down fast and quiet ones up slowly
 * (like the AGC of Plasmo Voice), then a limiter keeps peaks under full scale so nothing clips.
 * Gain moves only while the player is talking, so silence and room noise are not pumped up.
 */
final class AutoGain {
	private static final double TARGET_RMS = 4100; // ≈ -18 dBFS
	private static final double MAX_GAIN = 8; // +18 dB
	private static final double MIN_GAIN = 0.25;
	private static final double LIMIT = 30000;
	/** Per 20 ms frame: down quickly (~100 ms), up slowly (~1.5 s). */
	private static final double ATTACK = 0.2, RELEASE = 0.013;

	private double gain = 2;

	double gain() {
		return gain;
	}

	void process(short[] pcm, int n, boolean speaking) {
		if (speaking) {
			double sum = 0;
			for (int i = 0; i < n; i++) {
				sum += (double) pcm[i] * pcm[i];
			}
			double rms = Math.sqrt(sum / Math.max(1, n));
			if (rms > 30) {
				double want = Math.clamp(TARGET_RMS / rms, MIN_GAIN, MAX_GAIN);
				gain += (want - gain) * (want < gain ? ATTACK : RELEASE);
			}
		}

		// The gain for this frame, lowered for it alone if its peak would go past the limit.
		double g = gain;
		int peak = 0;
		for (int i = 0; i < n; i++) {
			peak = Math.max(peak, Math.abs(pcm[i]));
		}
		if (peak * g > LIMIT) {
			g = LIMIT / Math.max(1, peak);
		}
		for (int i = 0; i < n; i++) {
			pcm[i] = (short) Math.round(pcm[i] * g);
		}
	}
}
