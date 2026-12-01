package pro.minehouse.menu.voicechat;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import io.github.jaredmdobson.concentus.OpusApplication;
import io.github.jaredmdobson.concentus.OpusDecoder;
import io.github.jaredmdobson.concentus.OpusEncoder;

class VoiceChatTest {
	private static byte[] b(int v) {
		return new byte[] {(byte) v};
	}

	@Test
	void jitterBufferWaitsForLateFramesAndUsesFec() {
		JitterBuffer jb = new JitterBuffer();
		jb.put(10, b(10), false, 0);
		jb.put(12, b(12), false, 40);
		assertNull(jb.poll(true), "waits for three frames");
		jb.put(11, b(11), false, 40);
		assertEquals(10, jb.poll(false).opus()[0]);
		assertEquals(11, jb.poll(false).opus()[0]);
		assertEquals(12, jb.poll(false).opus()[0]);
		assertNull(jb.poll(false), "13 may still come: wait while the card has audio");
		jb.put(14, b(14), false, 80);
		JitterBuffer.Frame lost = jb.poll(true);
		assertNull(lost.opus(), "starving: 13 is lost");
		assertEquals(14, lost.fec()[0], "rebuilt from 14's FEC copy");
		jb.put(13, b(13), false, 80); // too late now
		assertEquals(14, jb.poll(false).opus()[0]);
		jb.put(15, b(15), true, 100);
		jb.put(9, b(9), false, 100); // too late
		assertEquals(15, jb.poll(false).opus()[0]);
		assertFalse(jb.playing());
	}

	@Test
	void lateFrameStillPlaysWhenItArrivesInTime() {
		JitterBuffer jb = new JitterBuffer();
		for (int i = 0; i < 3; i++) {
			jb.put(i, b(i), false);
		}
		for (int i = 0; i < 3; i++) {
			assertEquals(i, jb.poll(false).opus()[0]);
		}
		assertNull(jb.poll(false));
		jb.put(3, b(3), false);
		assertEquals(3, jb.poll(false).opus()[0]);
	}

	@Test
	void jitterBufferWrapsAt65536() {
		JitterBuffer jb = new JitterBuffer();
		jb.put(65535, b(1), false);
		jb.put(0, b(2), false);
		jb.put(1, b(3), true);
		assertEquals(1, jb.poll(false).opus()[0]);
		assertEquals(2, jb.poll(false).opus()[0]);
		assertEquals(3, jb.poll(false).opus()[0]);
		assertNull(jb.poll(true));
	}

	@Test
	void stallPausesAfterTwoConcealedFramesAndResumesInPlace() {
		JitterBuffer jb = new JitterBuffer();
		for (int i = 1; i <= 3; i++) {
			jb.put(i, b(i), false, i * 20);
		}
		for (int i = 1; i <= 3; i++) {
			assertEquals(i, jb.poll(false).opus()[0]);
		}
		assertNull(jb.poll(true).opus(), "4 concealed");
		assertNull(jb.poll(true).opus(), "5 concealed");
		assertNull(jb.poll(true), "nothing on the way: pause instead of concealing more");
		assertFalse(jb.playing());
		jb.put(4, b(4), false, 300); // already concealed: dropped
		for (int i = 6; i <= 20; i++) {
			jb.put(i, b(i), false, 300 + i);
		}
		assertTrue(jb.playing());
		assertEquals(6, jb.poll(false).opus()[0], "picks up where it paused");
	}

	@Test
	void burstyRouteGathersMoreBeforePlaying() {
		JitterBuffer clean = new JitterBuffer();
		JitterBuffer bursty = new JitterBuffer();
		for (int i = 0; i < 100; i++) {
			clean.put(i, b(i), false, i * 20.0);
			bursty.put(i, b(i), false, (i / 5) * 100.0 + 100); // five at a time every 100 ms
			clean.poll(false);
			bursty.poll(false);
		}
		assertEquals(JitterBuffer.MIN_FRAMES, clean.target());
		assertTrue(bursty.target() >= 6, "bursty target " + bursty.target());
		assertTrue(bursty.target() <= JitterBuffer.MAX_TARGET);
	}

	@Test
	void silenceBetweenPhrasesIsNotLateness() {
		JitterBuffer jb = new JitterBuffer();
		for (int i = 0; i < 10; i++) {
			jb.put(i, b(i), false, i * 20.0);
		}
		jb.put(10, null, true, 200);
		for (int i = 11; i < 20; i++) {
			jb.put(i, b(i), false, 5000 + i * 20.0);
		}
		assertEquals(JitterBuffer.MIN_FRAMES, jb.target());
	}

	@Test
	void autoGainLiftsQuietSpeechAndNeverClips() {
		AutoGain agc = new AutoGain();
		short[] quiet = new short[960];
		for (int k = 0; k < 50; k++) {
			for (int i = 0; i < quiet.length; i++) {
				quiet[i] = (short) (Math.sin(i * 0.1) * 600);
			}
			agc.process(quiet, quiet.length, true);
		}
		int peak = 0;
		for (short v : quiet) {
			peak = Math.max(peak, Math.abs(v));
		}
		assertTrue(peak > 2000, "quiet voice got louder: " + peak);

		short[] loud = new short[960];
		for (int k = 0; k < 5; k++) {
			for (int i = 0; i < loud.length; i++) {
				loud[i] = (short) (Math.sin(i * 0.1) * 32000);
			}
			agc.process(loud, loud.length, true);
		}
		for (short v : loud) {
			assertTrue(Math.abs(v) <= 32000);
		}
	}

	@Test
	void activationHoldsThroughShortPauses() {
		Activation a = new Activation();
		assertFalse(a.update(-60, -40));
		assertTrue(a.update(-20, -40));
		for (int i = 0; i < Activation.HANGOVER_FRAMES - 1; i++) {
			assertTrue(a.update(-60, -40));
		}
		assertFalse(a.update(-60, -40));
		short[] silence = new short[960];
		assertEquals(-100f, Activation.db(silence, 960));
	}

	@Test
	void wireRoundTripAndOpus() throws Exception {
		byte[] raw = new byte[16];
		raw[3] = 7;
		var key = VoiceWire.key(raw);
		OpusEncoder enc = new OpusEncoder(48000, 1, OpusApplication.OPUS_APPLICATION_VOIP);
		short[] pcm = new short[960];
		for (int i = 0; i < pcm.length; i++) {
			pcm[i] = (short) (8000 * Math.sin(i * 2 * Math.PI * 440 / 48000));
		}
		byte[] opus = new byte[1000];
		int n = enc.encode(pcm, 0, 960, opus, 0, opus.length);
		assertTrue(n > 0);
		byte[] body = VoiceWire.mic(3, VoiceWire.FLAG_END, opus, n);
		byte[] packet = VoiceWire.seal(key, VoiceWire.TO_SERVER, VoiceWire.MIC, 42, 9, body, 0, body.length);
		assertEquals(42, VoiceWire.peekPlayer(packet, packet.length));
		assertNull(VoiceWire.open(key, VoiceWire.TO_CLIENT, packet, packet.length), "direction is part of the nonce");
		VoiceWire.Opened in = VoiceWire.open(key, VoiceWire.TO_SERVER, packet, packet.length);
		assertEquals(3, in.body().getShort());
		assertEquals(VoiceWire.FLAG_END, in.body().get());
		byte[] frame = new byte[in.body().remaining()];
		in.body().get(frame);
		short[] out = new short[960];
		assertEquals(960, new OpusDecoder(48000, 1).decode(frame, 0, frame.length, out, 0, 960, false));
	}

	@Test
	void noiseSuppressorQuietsHiss() {
		java.util.Random r = new java.util.Random(1);
		NoiseSuppressor ns = new NoiseSuppressor();
		double before = 0, after = 0;
		for (int k = 0; k < 100; k++) {
			short[] f = new short[VoiceWire.FRAME_SAMPLES];
			for (int i = 0; i < f.length; i++) {
				f[i] = (short) (r.nextGaussian() * 1500);
			}
			double b0 = 0;
			for (short v : f) {
				b0 += v * v;
			}
			ns.process(f);
			if (k >= 50) {
				before += b0;
				for (short v : f) {
					after += v * v;
				}
			}
		}
		ns.close();
		assertTrue(after < before / 4, "hiss energy " + before + " -> " + after);
	}

	@Test
	void openAlPrefixIsDropped() {
		assertEquals("Voicemeeter Input (VB-Audio Voicemeeter VAIO)",
				VoiceScreen.deviceName("OpenAL Soft on Voicemeeter Input (VB-Audio Voicemeeter VAIO)"));
		assertEquals("по умолчанию", VoiceScreen.deviceName(""));
	}
}
