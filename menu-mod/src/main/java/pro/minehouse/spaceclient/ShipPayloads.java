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
	 * The ship's whole turn (see {@link ShipPhysics}): the quaternion from ship space to the world, and
	 * its front in ship space. Sent instead of {@link Turn} to clients that know it.
	 */
	public record Pose(int id, float qx, float qy, float qz, float qw, int frontX, int frontZ) implements CustomPacketPayload {
		public static final Type<Pose> TYPE = new Type<>(Identifier.fromNamespaceAndPath("minehouse-space", "ship_orient"));
		public static final StreamCodec<FriendlyByteBuf, Pose> CODEC = StreamCodec.of((buf, p) -> {
			buf.writeVarInt(p.id);
			buf.writeFloat(p.qx);
			buf.writeFloat(p.qy);
			buf.writeFloat(p.qz);
			buf.writeFloat(p.qw);
			buf.writeByte(p.frontX);
			buf.writeByte(p.frontZ);
		}, buf -> new Pose(buf.readVarInt(), buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readByte(), buf.readByte()));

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
			double x, double y, double z, float qx, float qy, float qz, float qw) implements CustomPacketPayload {
		public static final Type<Pilot> TYPE = new Type<>(Identifier.fromNamespaceAndPath("minehouse-space", "ship_pilot_6dof"));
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
			buf.writeFloat(p.qx);
			buf.writeFloat(p.qy);
			buf.writeFloat(p.qz);
			buf.writeFloat(p.qw);
		}, buf -> new Pilot(buf.readVarInt(), buf.readVarInt(), buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readFloat(),
				buf.readByte(), buf.readByte(), buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readFloat(), buf.readFloat(),
				buf.readFloat(), buf.readFloat()));

		@Override
		public Type<Pilot> type() {
			return TYPE;
		}
	}

	/** The server did not take the pilot's last move (too fast, into blocks): the ship is here. */
	public record Correct(int id, double x, double y, double z, float qx, float qy, float qz, float qw) implements CustomPacketPayload {
		public static final Type<Correct> TYPE = new Type<>(Identifier.fromNamespaceAndPath("minehouse-space", "ship_correct_6dof"));
		public static final StreamCodec<FriendlyByteBuf, Correct> CODEC = StreamCodec.of((buf, c) -> {
			buf.writeVarInt(c.id);
			buf.writeDouble(c.x);
			buf.writeDouble(c.y);
			buf.writeDouble(c.z);
			buf.writeFloat(c.qx);
			buf.writeFloat(c.qy);
			buf.writeFloat(c.qz);
			buf.writeFloat(c.qw);
		}, buf -> new Correct(buf.readVarInt(), buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readFloat(), buf.readFloat(),
				buf.readFloat(), buf.readFloat()));

		@Override
		public Type<Correct> type() {
			return TYPE;
		}
	}

	/** From the pilot's client: where it moved the ship this tick. */
	public record Control(int id, double x, double y, double z, float qx, float qy, float qz, float qw) implements CustomPacketPayload {
		public static final Type<Control> TYPE = new Type<>(Identifier.fromNamespaceAndPath("minehouse-space", "ship_control_6dof"));
		public static final StreamCodec<FriendlyByteBuf, Control> CODEC = StreamCodec.of((buf, c) -> {
			buf.writeVarInt(c.id);
			buf.writeDouble(c.x);
			buf.writeDouble(c.y);
			buf.writeDouble(c.z);
			buf.writeFloat(c.qx);
			buf.writeFloat(c.qy);
			buf.writeFloat(c.qz);
			buf.writeFloat(c.qw);
		}, buf -> new Control(buf.readVarInt(), buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readFloat(), buf.readFloat(),
				buf.readFloat(), buf.readFloat()));

		@Override
		public Type<Control> type() {
			return TYPE;
		}
	}

	/**
	 * The gravity lifts near a player with the client mod: block, column length, the way it works
	 * ({@code Direction} 3D value) and speed in hundredths (-100..100).
	 */
	public record Lifts(long[] pos, int[] lengths, int[] dirs, int[] speeds) implements CustomPacketPayload {
		public static final Type<Lifts> TYPE = new Type<>(Identifier.fromNamespaceAndPath("minehouse-space", "gravity_lifts"));
		public static final StreamCodec<FriendlyByteBuf, Lifts> CODEC = StreamCodec.of((buf, l) -> {
			buf.writeLongArray(l.pos);
			buf.writeVarIntArray(l.lengths);
			buf.writeVarIntArray(l.dirs);
			buf.writeVarIntArray(l.speeds);
		}, buf -> new Lifts(buf.readLongArray(), buf.readVarIntArray(), buf.readVarIntArray(), buf.readVarIntArray()));

		@Override
		public Type<Lifts> type() {
			return TYPE;
		}
	}

	/** From a client's lift menu: the lift at x y z goes at {@code speed} (-1..1). */
	public record LiftSpeed(int x, int y, int z, float speed) implements CustomPacketPayload {
		public static final Type<LiftSpeed> TYPE = new Type<>(Identifier.fromNamespaceAndPath("minehouse-space", "lift_speed"));
		public static final StreamCodec<FriendlyByteBuf, LiftSpeed> CODEC = StreamCodec.of((buf, l) -> {
			buf.writeVarInt(l.x);
			buf.writeVarInt(l.y);
			buf.writeVarInt(l.z);
			buf.writeFloat(l.speed);
		}, buf -> new LiftSpeed(buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readFloat()));

		@Override
		public Type<LiftSpeed> type() {
			return TYPE;
		}
	}

	/**
	 * Ship glue for a player holding it: each glued box near them (six ints: min x y z, max x y z) and
	 * the first corner they picked, if any ({@code picking}). Clients with the mod draw them as lines.
	 */
	public record GlueBoxes(int[] boxes, boolean picking, int x, int y, int z) implements CustomPacketPayload {
		public static final Type<GlueBoxes> TYPE = new Type<>(Identifier.fromNamespaceAndPath("minehouse-space", "glue_boxes"));
		public static final StreamCodec<FriendlyByteBuf, GlueBoxes> CODEC = StreamCodec.of((buf, g) -> {
			buf.writeVarIntArray(g.boxes);
			buf.writeBoolean(g.picking);
			buf.writeInt(g.x);
			buf.writeInt(g.y);
			buf.writeInt(g.z);
		}, buf -> new GlueBoxes(buf.readVarIntArray(), buf.readBoolean(), buf.readInt(), buf.readInt(), buf.readInt()));

		@Override
		public Type<GlueBoxes> type() {
			return TYPE;
		}
	}

	/** From a client: left click with the glue on a glued block, take that box's glue off. */
	public record GlueRemove(int x, int y, int z) implements CustomPacketPayload {
		public static final Type<GlueRemove> TYPE = new Type<>(Identifier.fromNamespaceAndPath("minehouse-space", "glue_remove"));
		public static final StreamCodec<FriendlyByteBuf, GlueRemove> CODEC = StreamCodec.of((buf, g) -> {
			buf.writeInt(g.x);
			buf.writeInt(g.y);
			buf.writeInt(g.z);
		}, buf -> new GlueRemove(buf.readInt(), buf.readInt(), buf.readInt()));

		@Override
		public Type<GlueRemove> type() {
			return TYPE;
		}
	}

	/**
	 * The planets from afar (SpaceLod): sections ({@code SectionPos} longs) and 64 voxels each (the client's
	 * Block.getId of the voxel's main state + 1, 0 for nothing; all 0: the section is gone). {@code reset}: forget what was sent before.
	 */
	public record Lod(boolean reset, long[] sections, int[] colours) implements CustomPacketPayload {
		public static final Type<Lod> TYPE = new Type<>(Identifier.fromNamespaceAndPath("minehouse-space", "lod"));
		public static final StreamCodec<FriendlyByteBuf, Lod> CODEC = StreamCodec.of((buf, l) -> {
			buf.writeBoolean(l.reset);
			buf.writeLongArray(l.sections);
			buf.writeVarIntArray(l.colours);
		}, buf -> new Lod(buf.readBoolean(), buf.readLongArray(), buf.readVarIntArray()));

		@Override
		public Type<Lod> type() {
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
		PayloadTypeRegistry.clientboundPlay().register(Lifts.TYPE, Lifts.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(GlueBoxes.TYPE, GlueBoxes.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(Lod.TYPE, Lod.CODEC);
		PayloadTypeRegistry.serverboundPlay().register(GlueRemove.TYPE, GlueRemove.CODEC);
		PayloadTypeRegistry.serverboundPlay().register(LiftSpeed.TYPE, LiftSpeed.CODEC);
		PayloadTypeRegistry.serverboundPlay().register(Control.TYPE, Control.CODEC);
	}
}
