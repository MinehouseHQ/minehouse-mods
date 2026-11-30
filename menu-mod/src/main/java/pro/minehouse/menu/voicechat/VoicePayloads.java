package pro.minehouse.menu.voicechat;

import java.util.List;
import java.util.UUID;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * Game-connection side of MineHouse Voice, a copy of the server's (minehouse-server
 * {@code mods/voice-mod}, {@code pro.minehouse.voice.Payloads}): change both together.
 *
 * <ol>
 * <li>client → {@link Hello} right after joining (it has voice support);</li>
 * <li>server → {@link Config}: where to send UDP, the player's id and key, the distance,
 *     whether a moderator muted them (sent again when that changes);</li>
 * <li>server → {@link Players}: who else is in voice, so the client can name speakers;</li>
 * <li>client → {@link State} when the player turns their mic or sound off.</li>
 * </ol>
 */
public final class VoicePayloads {
	private VoicePayloads() {
	}

	private static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath("minehouse-voice", path);
	}

	public record Hello(int protocol) implements CustomPacketPayload {
		public static final Type<Hello> TYPE = new Type<>(id("hello"));
		public static final StreamCodec<FriendlyByteBuf, Hello> CODEC = CustomPacketPayload.codec(
				(p, buf) -> buf.writeVarInt(p.protocol), buf -> new Hello(buf.readVarInt()));

		@Override
		public Type<Hello> type() {
			return TYPE;
		}
	}

	/** {@code mutedUntil}: 0 = not muted, -1 = for good, else epoch ms. */
	public record Config(int protocol, String host, int port, int playerId, byte[] key, int distance, long mutedUntil, String muteReason)
			implements CustomPacketPayload {
		public static final Type<Config> TYPE = new Type<>(id("config"));
		public static final StreamCodec<FriendlyByteBuf, Config> CODEC = CustomPacketPayload.codec(
				(p, buf) -> {
					buf.writeVarInt(p.protocol);
					buf.writeUtf(p.host, 255);
					buf.writeVarInt(p.port);
					buf.writeInt(p.playerId);
					buf.writeByteArray(p.key);
					buf.writeVarInt(p.distance);
					buf.writeLong(p.mutedUntil);
					buf.writeUtf(p.muteReason, 256);
				}, buf -> new Config(buf.readVarInt(), buf.readUtf(255), buf.readVarInt(), buf.readInt(), buf.readByteArray(64),
						buf.readVarInt(), buf.readLong(), buf.readUtf(256)));

		@Override
		public Type<Config> type() {
			return TYPE;
		}
	}

	public record Entry(int id, UUID uuid, String name) {
	}

	/** {@code reset}: forget everyone known before {@code add}. */
	public record Players(boolean reset, List<Entry> add, List<Integer> remove) implements CustomPacketPayload {
		public static final Type<Players> TYPE = new Type<>(id("players"));
		public static final StreamCodec<FriendlyByteBuf, Players> CODEC = CustomPacketPayload.codec(
				(p, buf) -> {
					buf.writeBoolean(p.reset);
					buf.writeVarInt(p.add.size());
					for (Entry e : p.add) {
						buf.writeInt(e.id);
						buf.writeUUID(e.uuid);
						buf.writeUtf(e.name, 64);
					}
					buf.writeVarInt(p.remove.size());
					for (int id : p.remove) {
						buf.writeInt(id);
					}
				}, buf -> {
					boolean reset = buf.readBoolean();
					int n = buf.readVarInt();
					List<Entry> add = new java.util.ArrayList<>(n);
					for (int i = 0; i < n; i++) {
						add.add(new Entry(buf.readInt(), buf.readUUID(), buf.readUtf(64)));
					}
					int m = buf.readVarInt();
					List<Integer> remove = new java.util.ArrayList<>(m);
					for (int i = 0; i < m; i++) {
						remove.add(buf.readInt());
					}
					return new Players(reset, add, remove);
				});

		@Override
		public Type<Players> type() {
			return TYPE;
		}
	}

	public record State(boolean micOff, boolean deafened) implements CustomPacketPayload {
		public static final Type<State> TYPE = new Type<>(id("state"));
		public static final StreamCodec<FriendlyByteBuf, State> CODEC = CustomPacketPayload.codec(
				(p, buf) -> {
					buf.writeBoolean(p.micOff);
					buf.writeBoolean(p.deafened);
				}, buf -> new State(buf.readBoolean(), buf.readBoolean()));

		@Override
		public Type<State> type() {
			return TYPE;
		}
	}

	static void register() {
		PayloadTypeRegistry.serverboundPlay().register(Hello.TYPE, Hello.CODEC);
		PayloadTypeRegistry.serverboundPlay().register(State.TYPE, State.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(Config.TYPE, Config.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(Players.TYPE, Players.CODEC);
	}
}
