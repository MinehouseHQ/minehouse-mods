package pro.minehouse.menu.voicechat;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.util.concurrent.atomic.AtomicLong;

import javax.crypto.SecretKey;

import pro.minehouse.menu.MinehouseMenu;

/**
 * The UDP link to the voice server: pings every second (so the server and NATs know where we
 * are), sends the microphone, passes received voices to {@link VoiceOutput}.
 */
final class VoiceConnection {
	private final InetSocketAddress server;
	private final int playerId;
	private final SecretKey key;
	private final VoiceOutput output;
	private final DatagramSocket socket;
	private final AtomicLong counter = new AtomicLong();
	private long lastIn = -1;
	private volatile long rttMs = -1;
	private volatile long lastPongAt;
	private volatile boolean closed;

	VoiceConnection(InetSocketAddress server, int playerId, byte[] key, VoiceOutput output) throws IOException {
		this.server = server;
		this.playerId = playerId;
		this.key = VoiceWire.key(key);
		this.output = output;
		this.socket = new DatagramSocket();
		this.socket.setTrafficClass(0xB8);
		Thread.ofPlatform().daemon().name("MineHouse Voice receive").start(this::receive);
		Thread.ofPlatform().daemon().name("MineHouse Voice ping").start(this::pings);
	}

	long rttMs() {
		return rttMs;
	}

	/** Heard from the server in the last few seconds. */
	boolean connected() {
		return System.currentTimeMillis() - lastPongAt < 4000;
	}

	void close() {
		closed = true;
		socket.close();
	}

	void sendMic(int seq, int flags, byte[] opus, int length) {
		send(VoiceWire.MIC, VoiceWire.mic(seq, flags, opus, length));
	}

	private void send(byte type, byte[] body) {
		if (closed) {
			return;
		}
		byte[] packet = VoiceWire.seal(key, VoiceWire.TO_SERVER, type, playerId, counter.incrementAndGet(), body, 0, body.length);
		try {
			socket.send(new DatagramPacket(packet, packet.length, server));
		} catch (IOException e) {
			if (!closed) {
				MinehouseMenu.LOG.debug("Voice: send failed: {}", e.toString());
			}
		}
	}

	private void report() {
		String mic = VoiceDiag.CAPTURE.drain();
		String heard = output.report();
		if (mic == null && heard == null) {
			return;
		}
		String text = (mic == null ? "" : mic) + (mic != null && heard != null ? " | " : "") + (heard == null ? "" : heard);
		byte[] body = text.getBytes(java.nio.charset.StandardCharsets.UTF_8);
		send(VoiceWire.REPORT, java.util.Arrays.copyOf(body, Math.min(body.length, 1000)));
	}

	private void pings() {
		long reportAt = System.currentTimeMillis() + VoiceDiag.EVERY_MS;
		while (!closed) {
			send(VoiceWire.PING, VoiceWire.ping(System.currentTimeMillis()));
			if (System.currentTimeMillis() >= reportAt) {
				reportAt += VoiceDiag.EVERY_MS;
				report();
			}
			try {
				Thread.sleep(1000);
			} catch (InterruptedException e) {
				return;
			}
		}
	}

	private void receive() {
		byte[] buf = new byte[VoiceWire.MAX_PACKET + 64];
		DatagramPacket packet = new DatagramPacket(buf, buf.length);

		while (!closed) {
			try {
				packet.setLength(buf.length);
				socket.receive(packet);
				VoiceWire.Opened in = VoiceWire.open(key, VoiceWire.TO_CLIENT, buf, packet.getLength());
				if (in == null || in.counter() <= lastIn - 1000) {
					continue;
				}
				lastIn = Math.max(lastIn, in.counter());
				handle(in.type(), in.body());
			} catch (IOException e) {
				if (!closed) {
					MinehouseMenu.LOG.debug("Voice: receive failed: {}", e.toString());
				}
			} catch (RuntimeException e) {
				MinehouseMenu.LOG.warn("Voice: bad packet", e);
			}
		}
	}

	private void handle(byte type, ByteBuffer body) {
		switch (type) {
			case VoiceWire.PONG -> {
				lastPongAt = System.currentTimeMillis();
				rttMs = lastPongAt - body.getLong();
			}
			case VoiceWire.VOICE -> {
				lastPongAt = Math.max(lastPongAt, System.currentTimeMillis() - 2000);
				int speaker = body.getInt();
				int seq = body.getShort() & 0xFFFF;
				int flags = body.get() & 0xFF;
				float x = body.getFloat(), y = body.getFloat(), z = body.getFloat();
				int distance = body.get() & 0xFF;
				byte[] opus = new byte[body.remaining()];
				body.get(opus);
				output.offer(speaker, seq, flags, x, y, z, distance, opus);
			}
			default -> {
			}
		}
	}
}
