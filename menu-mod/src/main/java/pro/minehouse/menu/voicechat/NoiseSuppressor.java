package pro.minehouse.menu.voicechat;

import de.maxhenkel.rnnoise4j.Denoiser;

import pro.minehouse.menu.MinehouseMenu;

/**
 * Noise suppression for the microphone (Timur 01.12): RNNoise, the small neural network that
 * Simple Voice Chat and Plasmo Voice use too, through RNNoise4J's natives for Windows, macOS and
 * Linux. Runs before AutoGain, so quiet hiss is not lifted along with the voice, and before the
 * voice activation level, so a fan does not keep the mic open.
 *
 * <p>RNNoise works on 10 ms at 48 kHz: each 20 ms frame goes through in two halves. When the
 * natives can't load on some platform, the microphone simply goes on without it.
 */
final class NoiseSuppressor implements AutoCloseable {
	private Denoiser denoiser;
	private boolean failed;
	private short[] half;

	/** Denoises one frame in place (the capture thread only). */
	void process(short[] frame) {
		Denoiser d = denoiser();
		if (d == null) {
			return;
		}
		int n = d.getFrameSize();
		if (half == null || half.length != n) {
			half = new short[n];
		}
		try {
			for (int off = 0; off + n <= frame.length; off += n) {
				System.arraycopy(frame, off, half, 0, n);
				d.denoiseInPlace(half);
				System.arraycopy(half, 0, frame, off, n);
			}
		} catch (Throwable e) {
			MinehouseMenu.LOG.warn("Voice: noise suppression failed, going on without it", e);
			close();
			failed = true;
		}
	}

	private Denoiser denoiser() {
		if (denoiser == null && !failed) {
			try {
				denoiser = new Denoiser();
			} catch (Throwable e) {
				failed = true;
				MinehouseMenu.LOG.warn("Voice: no noise suppression on this platform: {}", e.toString());
			}
		}
		return denoiser;
	}

	@Override
	public void close() {
		if (denoiser != null) {
			try {
				denoiser.close();
			} catch (Throwable ignored) {
			}
			denoiser = null;
		}
	}
}
