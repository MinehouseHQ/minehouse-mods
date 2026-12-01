package pro.minehouse.menu.voicechat;

import pro.minehouse.menu.Tr;
import java.nio.ShortBuffer;
import java.util.List;
import java.util.function.BooleanSupplier;

import org.lwjgl.openal.AL10;
import org.lwjgl.openal.ALC10;
import org.lwjgl.openal.ALC11;
import org.lwjgl.openal.ALUtil;
import org.lwjgl.system.MemoryUtil;

import io.github.jaredmdobson.concentus.OpusApplication;
import io.github.jaredmdobson.concentus.OpusEncoder;
import io.github.jaredmdobson.concentus.OpusSignal;

import pro.minehouse.menu.MinehouseMenu;

/**
 * Captures the microphone through OpenAL (ALC capture, no AL context needed), 20 ms at a time,
 * decides whether the player is talking (voice activation or push-to-talk), encodes with Opus
 * and hands each frame to the connection. The level of the last frame is kept for the settings
 * screen even when nothing is sent.
 */
final class Microphone {
	interface Sink {
		void frame(int seq, int flags, byte[] opus, int length);
	}

	/** The capture ring: 200 ms. */
	static final int CAPTURE_SAMPLES = VoiceWire.FRAME_SAMPLES * 10;

	private final String deviceName;
	private final VoiceSettings settings;
	private final BooleanSupplier pushToTalk;
	private final BooleanSupplier allowed;
	private final Sink sink;
	private final Activation activation = new Activation();
	private final AutoGain autoGain = new AutoGain();
	private final NoiseSuppressor noise = new NoiseSuppressor();
	private volatile boolean running = true;
	private volatile boolean talking;
	private volatile float levelDb = -100f;
	private volatile String failure;

	/**
	 * @param allowed false while the mic must stay quiet (mic off, muted by a moderator, not connected)
	 */
	Microphone(String deviceName, VoiceSettings settings, BooleanSupplier pushToTalk, BooleanSupplier allowed, Sink sink) {
		this.deviceName = deviceName;
		this.settings = settings;
		this.pushToTalk = pushToTalk;
		this.allowed = allowed;
		this.sink = sink;
		Thread.ofPlatform().daemon().name("MineHouse Voice microphone").start(this::run);
	}

	boolean talking() {
		return talking;
	}

	float levelDb() {
		return levelDb;
	}

	String failure() {
		return failure;
	}

	void close() {
		running = false;
	}

	static List<String> devices() {
		try {
			List<String> all = ALUtil.getStringList(MemoryUtil.NULL, ALC11.ALC_CAPTURE_DEVICE_SPECIFIER);
			return all == null ? List.of() : all;
		} catch (Throwable e) {
			return List.of();
		}
	}

	private long open(String name) {
		return ALC11.alcCaptureOpenDevice(name == null || name.isEmpty() ? (CharSequence) null : name, VoiceWire.SAMPLE_RATE, AL10.AL_FORMAT_MONO16,
				CAPTURE_SAMPLES);
	}

	private void run() {
		long device = 0;
		ShortBuffer buffer = MemoryUtil.memAllocShort(VoiceWire.FRAME_SAMPLES);
		try {
			device = open(deviceName);
			if (device == 0 && deviceName != null && !deviceName.isEmpty()) {
				device = open(null);
			}
			if (device == 0) {
				failure = Tr.s("микрофон не найден", "microphone not found");
				return;
			}
			ALC11.alcCaptureStart(device);

			OpusEncoder encoder = new OpusEncoder(VoiceWire.SAMPLE_RATE, 1, OpusApplication.OPUS_APPLICATION_VOIP);
			encoder.setBitrate(32_000);
			encoder.setComplexity(8);
			encoder.setSignalType(OpusSignal.OPUS_SIGNAL_VOICE);
			encoder.setUseInbandFEC(true);
			encoder.setPacketLossPercent(10);

			short[] frame = new short[VoiceWire.FRAME_SAMPLES];
			byte[] opus = new byte[1275];
			int seq = 0;
			boolean wasTalking = false;
			failure = null;

			while (running) {
				int available = ALC10.alcGetInteger(device, ALC11.ALC_CAPTURE_SAMPLES);
				if (available < VoiceWire.FRAME_SAMPLES) {
					Thread.sleep(5);
					continue;
				}
				buffer.clear();
				ALC11.alcCaptureSamples(device, buffer, VoiceWire.FRAME_SAMPLES);
				int backlog = available;
				buffer.get(frame);

				float gain = settings.micGain;
				if (gain != 1f) {
					for (int i = 0; i < frame.length; i++) {
						frame[i] = (short) Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, Math.round(frame[i] * gain)));
					}
				}

				if (settings.noiseSuppression) {
					noise.process(frame);
				}

				float db = Activation.db(frame, frame.length);
				levelDb = db;
				boolean voiceOn = activation.update(db, settings.thresholdDb);
				boolean wants = settings.mode == VoiceSettings.Mode.PUSH_TO_TALK ? pushToTalk.getAsBoolean() : voiceOn;
				boolean now = wants && allowed.getAsBoolean();

				if (now && settings.autoGain) {
					autoGain.process(frame, frame.length, db > settings.thresholdDb);
				}
				if (now) {
					int n = encoder.encode(frame, 0, VoiceWire.FRAME_SAMPLES, opus, 0, opus.length);
					sink.frame(seq, 0, opus, n);
					seq = (seq + 1) & 0xFFFF;
				} else if (wasTalking) {
					sink.frame(seq, VoiceWire.FLAG_END, opus, 0);
					seq = (seq + 1) & 0xFFFF;
					encoder.resetState();
				}
				VoiceDiag.CAPTURE.read(backlog, CAPTURE_SAMPLES, now);
				wasTalking = now;
				talking = now;
			}
		} catch (Throwable e) {
			failure = Tr.s("ошибка микрофона: ", "microphone error: ") + e;
			MinehouseMenu.LOG.warn("Voice: microphone failed", e);
		} finally {
			noise.close();
			talking = false;
			MemoryUtil.memFree(buffer);
			if (device != 0) {
				try {
					ALC11.alcCaptureStop(device);
					ALC11.alcCaptureCloseDevice(device);
				} catch (Throwable ignored) {
				}
			}
		}
	}
}
