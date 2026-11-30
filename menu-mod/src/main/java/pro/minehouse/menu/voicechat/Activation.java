package pro.minehouse.menu.voicechat;

/**
 * Voice activation: on as soon as a 20 ms frame is louder than the threshold, off after
 * {@link #HANGOVER_FRAMES} quiet frames so pauses between words don't chop the phrase.
 */
final class Activation {
	static final int HANGOVER_FRAMES = 20; // 400 ms

	private int quiet = HANGOVER_FRAMES;

	/** Loudness of a frame in dBFS (-100 for silence). */
	static float db(short[] frame, int length) {
		if (length == 0) {
			return -100f;
		}
		double sum = 0;
		for (int i = 0; i < length; i++) {
			double s = frame[i] / 32768.0;
			sum += s * s;
		}
		double rms = Math.sqrt(sum / length);
		return rms <= 1e-5 ? -100f : (float) (20 * Math.log10(rms));
	}

	boolean update(float db, float thresholdDb) {
		if (db >= thresholdDb) {
			quiet = 0;
		} else if (quiet < HANGOVER_FRAMES) {
			quiet++;
		}
		return quiet < HANGOVER_FRAMES;
	}

	void reset() {
		quiet = HANGOVER_FRAMES;
	}
}
