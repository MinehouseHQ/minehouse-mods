package pro.minehouse.menu.voicechat;

import pro.minehouse.menu.Tr;
import java.nio.IntBuffer;
import java.nio.ShortBuffer;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.lwjgl.openal.AL;
import org.lwjgl.openal.AL10;
import org.lwjgl.openal.AL11;
import org.lwjgl.openal.ALC;
import org.lwjgl.openal.ALC10;
import org.lwjgl.openal.ALCCapabilities;
import org.lwjgl.openal.ALUtil;
import org.lwjgl.openal.EXTThreadLocalContext;
import org.lwjgl.openal.ALC11;
import org.lwjgl.system.MemoryUtil;

import io.github.jaredmdobson.concentus.OpusDecoder;

import pro.minehouse.menu.MinehouseMenu;

/**
 * Plays the voices: an OpenAL device and context of our own, current only on our thread (ALC
 * thread-local context), so nothing here touches Minecraft's sound engine (a stray AL call there
 * once crashed the game, see {@code voicefix}). Each speaker is a streaming source placed where
 * they stand; OpenAL fades it with distance and pans it around the listener.
 */
final class VoiceOutput {
	private static final int QUEUED = 5;
	private static final long IDLE_MS = 30_000;

	private static final class Stream {
		final JitterBuffer jitter = new JitterBuffer();
		final OpusDecoder decoder;
		final ArrayDeque<Integer> freeBuffers = new ArrayDeque<>();
		int source;
		volatile float x, y, z;
		volatile int distance;
		volatile long lastPacketAt;
		/** Playback ran dry while the stream was playing (report). */
		volatile int underruns;
		boolean expecting;

		Stream() throws Exception {
			decoder = new OpusDecoder(VoiceWire.SAMPLE_RATE, 1);
		}
	}

	/** Where the camera is and where it looks, posted by the render thread. */
	record Ears(double x, double y, double z, float fx, float fy, float fz, float ux, float uy, float uz) {
	}

	private final Map<Integer, Stream> streams = new ConcurrentHashMap<>();
	private volatile Ears ears = new Ears(0, 0, 0, 0, 0, -1, 0, 1, 0);
	/** Settings and Minecraft's voice volume, multiplied; per-player volume separately. */
	private volatile float gain = 1f;
	private volatile java.util.function.IntFunction<Float> playerGain = id -> 1f;
	private volatile boolean running = true;
	/** Longest pause of the playback thread since the last report, ns. */
	private volatile long maxLoopGapNs;
	private volatile String failure;
	private final String deviceName;
	private final Thread thread;

	VoiceOutput(String deviceName) {
		this.deviceName = deviceName;
		thread = Thread.ofPlatform().daemon().name("MineHouse Voice playback").start(this::run);
	}

	/** Null when fine, else why there is no sound. */
	String failure() {
		return failure;
	}

	void ears(Ears e) {
		ears = e;
	}

	void gain(float g, java.util.function.IntFunction<Float> perPlayer) {
		gain = g;
		playerGain = perPlayer;
	}

	void offer(int speaker, int seq, int flags, float x, float y, float z, int distance, byte[] opus) {
		Stream s = streams.computeIfAbsent(speaker, id -> {
			try {
				return new Stream();
			} catch (Exception e) {
				throw new IllegalStateException(e);
			}
		});
		s.x = x;
		s.y = y;
		s.z = z;
		s.distance = distance;
		s.lastPacketAt = System.currentTimeMillis();
		s.jitter.put(seq, opus.length == 0 ? null : opus, (flags & VoiceWire.FLAG_END) != 0);
	}

	/** One line per speaker heard since the last call ("#id ..."), and the playback thread's worst pause. */
	String report() {
		StringBuilder out = new StringBuilder();
		for (Map.Entry<Integer, Stream> e : streams.entrySet()) {
			Stream s = e.getValue();
			String line = s.jitter.drain();
			int under = s.underruns;
			s.underruns = 0;
			if (line != null) {
				out.append(out.isEmpty() ? "" : "; ").append('#').append(e.getKey()).append(' ').append(line)
						.append(", underruns ").append(under);
			}
		}
		if (out.isEmpty()) {
			return null;
		}
		long gap = maxLoopGapNs / 1_000_000;
		maxLoopGapNs = 0;
		return out.append("; playback gap<=").append(gap).append(" ms").toString();
	}

	/** Who is talking now (by voice id). */
	boolean speaking(int id) {
		Stream s = streams.get(id);
		return s != null && System.currentTimeMillis() - s.lastPacketAt < 300;
	}

	void close() {
		running = false;
	}

	static List<String> devices() {
		try {
			List<String> all = ALUtil.getStringList(MemoryUtil.NULL, ALC11.ALC_ALL_DEVICES_SPECIFIER);
			return all == null ? List.of() : all;
		} catch (Throwable e) {
			return List.of();
		}
	}

	private void run() {
		long device = 0, context = 0;
		try {
			device = deviceName == null || deviceName.isEmpty() ? ALC10.alcOpenDevice((CharSequence) null) : ALC10.alcOpenDevice(deviceName);
			if (device == 0 && deviceName != null && !deviceName.isEmpty()) {
				device = ALC10.alcOpenDevice((CharSequence) null);
			}
			if (device == 0) {
				failure = Tr.s("нет устройства вывода звука", "no audio output device");
				return;
			}
			ALCCapabilities alc = ALC.createCapabilities(device);
			if (!alc.ALC_EXT_thread_local_context) {
				failure = Tr.s("OpenAL без ALC_EXT_thread_local_context", "OpenAL without ALC_EXT_thread_local_context");
				return;
			}
			context = ALC10.alcCreateContext(device, (IntBuffer) null);
			if (context == 0 || !EXTThreadLocalContext.alcSetThreadContext(context)) {
				failure = Tr.s("не удалось создать звуковой контекст", "couldn't create an audio context");
				return;
			}
			AL.createCapabilities(alc);
			AL10.alDistanceModel(AL11.AL_LINEAR_DISTANCE_CLAMPED);
			failure = null;
			loop();
		} catch (Throwable e) {
			failure = Tr.s("ошибка звука: ", "audio error: ") + e;
			MinehouseMenu.LOG.warn("Voice: playback failed", e);
		} finally {
			for (Stream s : streams.values()) {
				release(s);
			}
			streams.clear();
			try {
				if (context != 0) {
					EXTThreadLocalContext.alcSetThreadContext(0);
					ALC10.alcDestroyContext(context);
				}
				if (device != 0) {
					ALC10.alcCloseDevice(device);
				}
			} catch (Throwable ignored) {
			}
		}
	}

	private void loop() throws InterruptedException {
		short[] pcm = new short[VoiceWire.FRAME_SAMPLES * 6];
		ShortBuffer native_ = MemoryUtil.memAllocShort(pcm.length);
		long lastTick = 0;
		try {
			while (running) {
				Ears e = ears;
				AL10.alListener3f(AL10.AL_POSITION, (float) e.x(), (float) e.y(), (float) e.z());
				float[] orientation = {e.fx(), e.fy(), e.fz(), e.ux(), e.uy(), e.uz()};
				AL10.alListenerfv(AL10.AL_ORIENTATION, orientation);

				long now = System.currentTimeMillis();
				long tick = System.nanoTime();
				if (lastTick != 0) {
					maxLoopGapNs = Math.max(maxLoopGapNs, tick - lastTick);
				}
				lastTick = tick;
				for (Map.Entry<Integer, Stream> entry : streams.entrySet()) {
					Stream s = entry.getValue();
					if (now - s.lastPacketAt > IDLE_MS) {
						release(s);
						streams.remove(entry.getKey());
						continue;
					}
					feed(entry.getKey(), s, pcm, native_);
				}
				Thread.sleep(5);
			}
		} finally {
			MemoryUtil.memFree(native_);
		}
	}

	private void feed(int id, Stream s, short[] pcm, ShortBuffer native_) {
		if (s.source == 0) {
			s.source = AL10.alGenSources();
			int[] buffers = new int[QUEUED + 2];
			AL10.alGenBuffers(buffers);
			for (int b : buffers) {
				s.freeBuffers.add(b);
			}
			AL10.alSourcef(s.source, AL10.AL_ROLLOFF_FACTOR, 1f);
		}

		int processed = AL10.alGetSourcei(s.source, AL10.AL_BUFFERS_PROCESSED);
		for (int i = 0; i < processed; i++) {
			s.freeBuffers.add(AL10.alSourceUnqueueBuffers(s.source));
		}

		int queued = AL10.alGetSourcei(s.source, AL10.AL_BUFFERS_QUEUED);
		if (queued == 0 && s.expecting) {
			s.underruns++;
		}
		float volume = Math.max(0f, gain * playerGain.apply(id));
		while (queued < QUEUED && !s.freeBuffers.isEmpty()) {
			// Less than 40 ms left to play: a frame still missing is lost (FEC or concealment).
			JitterBuffer.Frame frame = s.jitter.poll(queued < 2);
			if (frame == null) {
				break;
			}
			if (frame.opus() == null && frame.end()) {
				s.decoder.resetState(); // the end marker of a phrase carries no sound
				continue;
			}
			int n;
			try {
				if (frame.opus() != null) {
					n = s.decoder.decode(frame.opus(), 0, frame.opus().length, pcm, 0, pcm.length, false);
				} else if (frame.fec() != null) {
					n = s.decoder.decode(frame.fec(), 0, frame.fec().length, pcm, 0, VoiceWire.FRAME_SAMPLES, true);
				} else {
					n = s.decoder.decode(null, 0, 0, pcm, 0, VoiceWire.FRAME_SAMPLES, false);
				}
			} catch (Exception e) {
				n = 0;
			}
			if (n <= 0) {
				continue;
			}
			// Volume in the samples, not AL_GAIN: OpenAL caps a source's gain at 1, and players
			// may be turned up to 200 %. Soft clipping instead of hard wrap-around above full scale.
			if (volume != 1f) {
				for (int i = 0; i < n; i++) {
					pcm[i] = soft(pcm[i] * volume);
				}
			}
			native_.clear();
			native_.put(pcm, 0, n).flip();
			int buffer = s.freeBuffers.poll();
			AL10.alBufferData(buffer, AL10.AL_FORMAT_MONO16, native_, VoiceWire.SAMPLE_RATE);
			AL10.alSourceQueueBuffers(s.source, buffer);
			queued++;
			if (frame.end()) {
				s.decoder.resetState();
			}
		}

		s.expecting = queued > 0 && s.jitter.playing();

		float max = Math.max(2, s.distance);
		AL10.alSource3f(s.source, AL10.AL_POSITION, s.x, s.y, s.z);
		// Full volume within a quarter of the range, then a straight fade to silence at its edge.
		AL10.alSourcef(s.source, AL10.AL_REFERENCE_DISTANCE, Math.max(1f, max / 4));
		AL10.alSourcef(s.source, AL10.AL_MAX_DISTANCE, max);
		AL10.alSourcef(s.source, AL10.AL_GAIN, 1f);

		if (queued > 0 && AL10.alGetSourcei(s.source, AL10.AL_SOURCE_STATE) != AL10.AL_PLAYING) {
			AL10.alSourcePlay(s.source);
		}
	}

	/** Above ~80 % of full scale, bend smoothly towards it instead of clipping. */
	static short soft(float v) {
		float knee = 26000f;
		float a = Math.abs(v);
		if (a <= knee) {
			return (short) Math.round(v);
		}
		float room = 32767f - knee;
		float over = (a - knee) / room;
		float out = knee + room * (float) Math.tanh(over);
		return (short) Math.round(Math.copySign(out, v));
	}

	private static void release(Stream s) {
		try {
			if (s.source != 0) {
				AL10.alSourceStop(s.source);
				int queued = AL10.alGetSourcei(s.source, AL10.AL_BUFFERS_QUEUED);
				for (int i = 0; i < queued; i++) {
					s.freeBuffers.add(AL10.alSourceUnqueueBuffers(s.source));
				}
				AL10.alDeleteSources(s.source);
				for (int b : s.freeBuffers) {
					AL10.alDeleteBuffers(b);
				}
				s.source = 0;
				s.freeBuffers.clear();
			}
		} catch (Throwable ignored) {
		}
	}
}
