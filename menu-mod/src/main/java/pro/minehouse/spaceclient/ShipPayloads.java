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

	/**
	 * The ship's whole turn (see {@link ShipPhysics}): yaw, pitch and roll in degrees, and its front in
	 * ship space, which pitch and roll go about. Sent instead of {@link Turn} to clients that know it.
	 */
	public record Pose(int id, float yaw, float pitch, float roll, int frontX, int frontZ) implements CustomPacketPayload {
		public static final Type<Pose> TYPE = new Type<>(Identifier.fromNamespaceAndPath("minehouse-space", "ship_pose"));
		public static final StreamCodec<FriendlyByteBuf, Pose> CODEC = StreamCodec.of((buf, p) -> {
			buf.writeVarInt(p.id);
			buf.writeFloat(p.yaw);
			buf.writeFloat(p.pitch);
			buf.writeFloat(p.roll);
			buf.writeByte(p.frontX);
			buf.writeByte(p.frontZ);
		}, buf -> new Pose(buf.readVarInt(), buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readByte(), buf.readByte()));

		@Override
		public Type<Pose> type() {
			return TYPE;
		}
	}

	/**
	 * You fly ship {@code id} now, sitting on entity {@code seat} at {@code seatX/Y/Z} in ship space:
	 * move it yourself from this state with {@link ShipPhysics} and send {@link Control} every tick.
	 * {@code id} -1: you no longer fly anything.
	 */
	public record Pilot(int id, int seat, float seatX, float seatY, float seatZ, float power, int frontX, int frontZ,
			double x, double y, double z, float yaw, float pitch, float roll) implements CustomPacketPayload {
		public static final Type<Pilot> TYPE = new Type<>(Identifier.fromNamespaceAndPath("minehouse-space", "ship_pilot"));
		public static final StreamCodec<FriendlyByteBuf, Pilot> CODEC = StreamCodec.of((buf, p) -> {
			buf.writeVarInt(p.id);
			buf.writeVarInt(p.seat);
			buf.writeFloat(p.seatX);
			buf.writeFloat(p.seatY);
			buf.writeFloat(p.seatZ);
			buf.writeFloat(p.power);
			buf.writeByte(p.frontX);
			buf.writeByte(p.frontZ);
			buf.writeDouble(p.x);
			buf.writeDouble(p.y);
			buf.writeDouble(p.z);
			buf.writeFloat(p.yaw);
			buf.writeFloat(p.pitch);
			buf.writeFloat(p.roll);
		}, buf -> new Pilot(buf.readVarInt(), buf.readVarInt(), buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readFloat(),
				buf.readByte(), buf.readByte(), buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readFloat(), buf.readFloat(),
				buf.readFloat()));

		@Override
		public Type<Pilot> type() {
			return TYPE;
		}
	}

	/** The server did not take the pilot's last move (too fast, into blocks): the ship is here. */
	public record Correct(int id, double x, double y, double z, float yaw, float pitch, float roll) implements CustomPacketPayload {
		public static final Type<Correct> TYPE = new Type<>(Identifier.fromNamespaceAndPath("minehouse-space", "ship_correct"));
		public static final StreamCodec<FriendlyByteBuf, Correct> CODEC = StreamCodec.of((buf, c) -> {
			buf.writeVarInt(c.id);
			buf.writeDouble(c.x);
			buf.writeDouble(c.y);
			buf.writeDouble(c.z);
			buf.writeFloat(c.yaw);
			buf.writeFloat(c.pitch);
			buf.writeFloat(c.roll);
		}, buf -> new Correct(buf.readVarInt(), buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readFloat(), buf.readFloat(),
				buf.readFloat()));

		@Override
		public Type<Correct> type() {
			return TYPE;
		}
	}

	/** From the pilot's client: where it moved the ship this tick. */
	public record Control(int id, double x, double y, double z, float yaw, float pitch, float roll) implements CustomPacketPayload {
		public static final Type<Control> TYPE = new Type<>(Identifier.fromNamespaceAndPath("minehouse-space", "ship_control"));
		public static final StreamCodec<FriendlyByteBuf, Control> CODEC = StreamCodec.of((buf, c) -> {
			buf.writeVarInt(c.id);
			buf.writeDouble(c.x);
			buf.writeDouble(c.y);
			buf.writeDouble(c.z);
			buf.writeFloat(c.yaw);
			buf.writeFloat(c.pitch);
			buf.writeFloat(c.roll);
		}, buf -> new Control(buf.readVarInt(), buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readFloat(), buf.readFloat(),
				buf.readFloat()));

		@Override
		public Type<Control> type() {
			return TYPE;
		}
	}

	static void register() {
		PayloadTypeRegistry.clientboundPlay().register(Shape.TYPE, Shape.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(Turn.TYPE, Turn.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(Gone.TYPE, Gone.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(Pose.TYPE, Pose.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(Pilot.TYPE, Pilot.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(Correct.TYPE, Correct.CODEC);
		PayloadTypeRegistry.serverboundPlay().register(Control.TYPE, Control.CODEC);
	}
}
