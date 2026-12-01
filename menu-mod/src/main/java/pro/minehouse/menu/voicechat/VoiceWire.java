package pro.minehouse.menu.voicechat;

import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * The UDP wire format of MineHouse Voice, a copy of the server's
 * (minehouse-server {@code mods/voice-mod}, {@code pro.minehouse.voice.VoiceWire}): change both together.
 *
 * <pre>
 * header (14 bytes, sent in clear, authenticated):
 *   u8  magic 'M' (0x4D)
 *   u8  type
 *   i32 player id (the sender's id client→server, 0 server→client)
 *   i64 counter (per key and direction, never repeats)
 * body: AES-128-GCM with the player's key, nonce = direction byte, 3 zero bytes, counter;
 *       16-byte tag at the end.
 *
 * PING  c→s  u64 client time ms           (every second; tells the server where the client is)
 * PONG  s→c  u64 the same time            (round trip for the settings screen)
 * MIC   c→s  u16 seq, u8 flags, opus      (20 ms of 48 kHz mono; flags END = last of a phrase)
 * VOICE s→c  i32 speaker, u16 seq, u8 flags, f32 x, f32 y, f32 z, u8 distance, opus
 * REPORT c→s UTF-8 text                  (every 10 s while voice flows: capture and playback health)
 * </pre>
 *
 * The key reaches the client inside the game connection ({@code minehouse-voice:config}), so a
 * packet that decrypts comes from that player and nobody can listen in or speak for someone.
 */
public final class VoiceWire {
	public static final int PROTOCOL = 1;
	public static final byte MAGIC = 0x4D;
	public static final int HEADER = 14;
	public static final int TAG = 16;
	public static final int MAX_PACKET = 1400;

	public static final byte PING = 1;
	public static final byte PONG = 2;
	public static final byte MIC = 3;
	public static final byte VOICE = 4;
	public static final byte REPORT = 5;

	public static final int FLAG_END = 1;

	public static final byte TO_SERVER = 0;
	public static final byte TO_CLIENT = 1;

	public static final int SAMPLE_RATE = 48_000;
	public static final int FRAME_SAMPLES = 960;

	private static final ThreadLocal<Cipher> CIPHER = ThreadLocal.withInitial(() -> {
		try {
			return Cipher.getInstance("AES/GCM/NoPadding");
		} catch (GeneralSecurityException e) {
			throw new IllegalStateException(e);
		}
	});

	private VoiceWire() {
	}

	public static SecretKey key(byte[] raw) {
		return new SecretKeySpec(raw, "AES");
	}

	/** A packet that decrypted: its header fields and the body in clear. */
	public record Opened(byte type, int playerId, long counter, ByteBuffer body) {
	}

	/** The id in a packet's header, read before we know whose key to try; -1 if it is not ours. */
	public static int peekPlayer(byte[] packet, int length) {
		if (length < HEADER + TAG || packet[0] != MAGIC) {
			return -1;
		}
		return ByteBuffer.wrap(packet, 2, 4).getInt();
	}

	public static byte[] seal(SecretKey key, byte direction, byte type, int playerId, long counter, byte[] body, int offset, int length) {
		ByteBuffer out = ByteBuffer.allocate(HEADER + length + TAG);
		out.put(MAGIC).put(type).putInt(playerId).putLong(counter);

		try {
			Cipher cipher = CIPHER.get();
			cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG * 8, nonce(direction, counter)));
			cipher.updateAAD(out.array(), 0, HEADER);
			cipher.doFinal(body, offset, length, out.array(), HEADER);
		} catch (GeneralSecurityException e) {
			throw new IllegalStateException(e);
		}

		return out.array();
	}

	/** Null when the packet is malformed or was not sealed with this key in this direction. */
	public static Opened open(SecretKey key, byte direction, byte[] packet, int length) {
		if (length < HEADER + TAG || packet[0] != MAGIC) {
			return null;
		}

		ByteBuffer head = ByteBuffer.wrap(packet, 0, HEADER);
		head.get();
		byte type = head.get();
		int playerId = head.getInt();
		long counter = head.getLong();

		try {
			Cipher cipher = CIPHER.get();
			cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG * 8, nonce(direction, counter)));
			cipher.updateAAD(packet, 0, HEADER);
			byte[] body = cipher.doFinal(packet, HEADER, length - HEADER);
			return new Opened(type, playerId, counter, ByteBuffer.wrap(body));
		} catch (GeneralSecurityException e) {
			return null;
		}
	}

	private static byte[] nonce(byte direction, long counter) {
		return ByteBuffer.allocate(12).put(direction).put((byte) 0).put((byte) 0).put((byte) 0).putLong(counter).array();
	}

	public static byte[] ping(long time) {
		return ByteBuffer.allocate(8).putLong(time).array();
	}

	public static byte[] mic(int seq, int flags, byte[] opus, int opusLength) {
		return ByteBuffer.allocate(3 + opusLength).putShort((short) seq).put((byte) flags).put(opus, 0, opusLength).array();
	}

	public static byte[] voice(int speaker, int seq, int flags, float x, float y, float z, int distance, byte[] opus, int opusOffset, int opusLength) {
		return ByteBuffer.allocate(20 + opusLength).putInt(speaker).putShort((short) seq).put((byte) flags)
				.putFloat(x).putFloat(y).putFloat(z).put((byte) Math.min(255, distance)).put(opus, opusOffset, opusLength).array();
	}
}
