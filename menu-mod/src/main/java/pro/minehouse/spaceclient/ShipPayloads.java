package pro.minehouse.spaceclient;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.Block;

/**
 * What players with the MineHouse client mod get about a ship, so they draw it as one model that
 * turns smoothly instead of the block displays (which are re-posed only every few ticks). Must
 * match pro.minehouse.space.ShipNet in the Space mod (mods/space-mod).
 */
public final class ShipPayloads {
	private ShipPayloads() {
	}

	/**
	 * A ship {@code id} carried by the display {@code root} (its position is the ship's), and the
	 * display of each part in {@code displays}. Each part is four ints in {@code parts}: x, y, z in
	 * ship space and the state as a client sees it ({@link Block#getId}). {@code yaw} is the ship's turn now.
	 */
	public record Shape(int id, int root, float yaw, int[] parts, int[] displays) implements CustomPacketPayload {
		public static final Type<Shape> TYPE = new Type<>(Identifier.fromNamespaceAndPath("minehouse-space", "ship"));
		public static final StreamCodec<FriendlyByteBuf, Shape> CODEC = StreamCodec.of((buf, s) -> {
			buf.writeVarInt(s.id);
			buf.writeVarInt(s.root);
			buf.writeFloat(s.yaw);
			buf.writeVarIntArray(s.parts);
			buf.writeVarIntArray(s.displays);
		}, buf -> new Shape(buf.readVarInt(), buf.readVarInt(), buf.readFloat(), buf.readVarIntArray(), buf.readVarIntArray()));

		@Override
		public Type<Shape> type() {
			return TYPE;
		}
	}

	/** The ship's turn this tick, in degrees clockwise from above, and how fast it turns (degrees a tick). */
	public record Turn(int id, float yaw, float rate) implements CustomPacketPayload {
		public static final Type<Turn> TYPE = new Type<>(Identifier.fromNamespaceAndPath("minehouse-space", "ship_turn"));
		public static final StreamCodec<FriendlyByteBuf, Turn> CODEC = StreamCodec.of((buf, t) -> {
			buf.writeVarInt(t.id);
			buf.writeFloat(t.yaw);
			buf.writeFloat(t.rate);
		}, buf -> new Turn(buf.readVarInt(), buf.readFloat(), buf.readFloat()));

		@Override
		public Type<Turn> type() {
			return TYPE;
		}
	}

	/** The ship landed or went out of sight. */
	public record Gone(int id) implements CustomPacketPayload {
		public static final Type<Gone> TYPE = new Type<>(Identifier.fromNamespaceAndPath("minehouse-space", "ship_gone"));
		public static final StreamCodec<FriendlyByteBuf, Gone> CODEC = StreamCodec.of((buf, g) -> buf.writeVarInt(g.id),
				buf -> new Gone(buf.readVarInt()));

		@Override
		public Type<Gone> type() {
			return TYPE;
		}
	}

	static void register() {
		PayloadTypeRegistry.clientboundPlay().register(Shape.TYPE, Shape.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(Turn.TYPE, Turn.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(Gone.TYPE, Gone.CODEC);
	}
}
