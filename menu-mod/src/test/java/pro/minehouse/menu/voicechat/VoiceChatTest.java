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
	void jitterBufferOrdersAndConceals() {
		JitterBuffer jb = new JitterBuffer();
		jb.put(10, b(10), false);
		assertNull(jb.poll(), "waits for a second frame");
		jb.put(12, b(12), false);
		jb.put(11, b(11), false);
		assertEquals(10, jb.poll().opus()[0]);
		assertEquals(11, jb.poll().opus()[0]);
		assertEquals(12, jb.poll().opus()[0]);
		assertSame(JitterBuffer.Frame.LOST, jb.poll());
		jb.put(14, b(14), true);
		jb.put(9, b(9), false); // too late
		assertEquals(14, jb.poll().opus()[0]);
		assertFalse(jb.playing());
	}

	@Test
	void jitterBufferWrapsAt65536() {
		JitterBuffer jb = new JitterBuffer();
		jb.put(65535, b(1), false);
		jb.put(0, b(2), false);
		jb.put(1, b(3), true);
		assertEquals(1, jb.poll().opus()[0]);
		assertEquals(2, jb.poll().opus()[0]);
		assertEquals(3, jb.poll().opus()[0]);
		assertNull(jb.poll());
	}

	@Test
	void jitterBufferGivesUpAfterLongSilence() {
		JitterBuffer jb = new JitterBuffer();
		jb.put(1, b(1), false);
		jb.put(2, b(2), false);
		jb.poll();
		jb.poll();
		for (int i = 0; i < JitterBuffer.MAX_LOST; i++) {
			assertSame(JitterBuffer.Frame.LOST, jb.poll());
		}
		assertNull(jb.poll());
		assertFalse(jb.playing());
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
}
