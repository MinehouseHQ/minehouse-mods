package pro.minehouse.spaceclient;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;


import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.color.block.BlockTintSource;
import net.minecraft.client.model.geom.builders.UVPair;
import net.minecraft.client.renderer.block.BlockStateModelSet;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Ships of the Space mod (mods/space-mod), for players with this mod: one model of all the ship's
 * blocks, drawn every frame where the ship's root display is, turned by the ship's own turn eased
 * between ticks. The block displays that model replaces are not drawn (blocks with their own
 * renderer, chests and such, still are). Riding a ship, the camera turns along with it.
 *
 * <p>The pilot's own client flies the ship ({@link ShipPhysics}, like a vanilla boat): it moves it
 * here at once, draws it and the pilot where it moved it, and tells the server, which checks it.
 * The mouse turns the ship itself, all the way round about all its axes (R and the mouse roll it),
 * and the pilot's view is the ship's: the camera turns with it, upside down and all.
 */
public final class ShipClient {
	/** Floats per vertex: x, y, z, u, v. */
	private static final int F = 5;
	/** Like the root display's teleport duration, so the turn keeps up with the move. */
	private static final int TURN_STEPS = 3;
	private static final Direction[] DIRS = { null, Direction.DOWN, Direction.UP, Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST };

	record Quad(float[] xyzuv, int color, int emission) {
	}

	static final class Ship {
		final ShipPayloads.Shape shape;
		final List<Quad> solid = new ArrayList<>();
		final List<Quad> translucent = new ArrayList<>();
		final Set<Integer> hidden = new HashSet<>();
		/** How far a block of it is from its middle, at most. */
		double radius;
		final org.joml.Quaternionf rotO = new org.joml.Quaternionf();
		final org.joml.Quaternionf rot = new org.joml.Quaternionf();
		final org.joml.Quaternionf target = new org.joml.Quaternionf();
		int frontX, frontZ = -1;
		int steps;
		/** Where the server had it, by step ({@link ShipPayloads.Move}), the last two seconds or so. */
		final java.util.ArrayDeque<ShipPayloads.Move> moves = new java.util.ArrayDeque<>();
		/** The step drawn at the end of this client tick: a little behind the newest move. */
		double clock = Double.NaN;
		/** How far {@link #clock} is from where it should be, averaged over a second or so. */
		double lag;
		/** Where it is drawn, last tick and this one (from {@link #moves}); null before the first move. */
		Vec3 posO, pos;

		Ship(ShipPayloads.Shape shape) {
			this.shape = shape;
			rot.rotationY(-shape.yaw() * Mth.DEG_TO_RAD);
			rotO.set(rot);
			target.set(rot);
		}

		float yaw(float partial) {
			return ShipPhysics.heading(orientation(partial), frontX, frontZ);
		}

		org.joml.Quaternionf orientation(float partial) {
			return rotO.slerp(rot, partial, new org.joml.Quaternionf());
		}
	}

	/** The ship this client flies, moved here ({@link ShipPhysics}) and sent to the server. */
	static final class Piloting {
		final int id;
		final int seat;
		/** Where the pilot's seat is in ship space. */
		final Vec3 seatAt;
		final double power;
		final ShipPhysics.State state;
		Vec3 posO;

		Piloting(ShipPayloads.Pilot p) {
			id = p.id();
			seat = p.seat();
			seatAt = new Vec3(p.seatX(), p.seatY(), p.seatZ());
			power = p.power();
			state = new ShipPhysics.State(new Vec3(p.x(), p.y(), p.z()), 0, p.frontX(), p.frontZ());
			state.turnTo(new org.joml.Quaternionf(p.qx(), p.qy(), p.qz(), p.qw()));
			posO = state.pos;
		}

		Vec3 seatPos() {
			return state.toWorld(seatAt).add(0, ShipPhysics.RIDE_DROP, 0);
		}
	}

	private static Piloting piloting;
	/** Degrees the mouse turned the ship since the last tick: about its top, its side and (R held) its front. */
	private static float turnYaw, turnPitch, turnRoll;
	/** Eye height of the pilot, in ship space above where they stand. */
	private static final double EYE = 1.62;
	static net.minecraft.client.KeyMapping rollKey;
	/** Held: brake to a stop, like Outer Wilds' "match velocity". */
	static net.minecraft.client.KeyMapping matchKey;
	/** The selftest's set course instead of the keys, by tick. */
	static java.util.function.IntFunction<ShipPhysics.Controls> demoControls;
	private static int predictTicks;

	private static final Map<Integer, Ship> SHIPS = new HashMap<>();
	/** The ship turn the camera last followed, by ship, while riding one. */
	private static int ridingShip = -1;
	private static float ridingYaw;

	private ShipClient() {
	}

	// ------------------------------------------------------------------ packets

	static void receive(ShipPayloads.Shape shape) {
		SHIPS.put(shape.id(), build(shape));
		ShipDeck.reshaped(shape.id());
	}

	static void receive(ShipPayloads.Turn turn) {
		Ship s = SHIPS.get(turn.id());
		if (s != null) {
			s.target.rotationY(-turn.yaw() * Mth.DEG_TO_RAD);
			s.steps = TURN_STEPS;
		}
	}

	static void receive(ShipPayloads.Move m) {
		Ship s = SHIPS.get(m.id());
		if (s == null) {
			return;
		}
		if (!s.moves.isEmpty() && m.tick() <= s.moves.peekLast().tick()) {
			// A ship reused its id or started over: begin again.
			s.moves.clear();
			s.clock = Double.NaN;
		}
		s.moves.addLast(m);
		while (s.moves.size() > 40) {
			s.moves.removeFirst();
		}
	}

	/** How many steps behind the newest move a ship is drawn: room for packets that come late or bunched. */
	private static final double BEHIND = 4;

	/**
	 * Moves the clock a tick on, nudged toward {@link #BEHIND} the newest move, and sets where the ship is drawn
	 * from the two moves round it (no guessing past the newest). True if it is drawn from moves.
	 */
	private static boolean glide(Ship s) {
		if (s.moves.isEmpty()) {
			return false;
		}
		double want = s.moves.peekLast().tick() - BEHIND;
		if (Double.isNaN(s.clock) || Math.abs(s.clock + 1 - want) > 8) {
			s.clock = want;
			s.lag = 0;
		} else {
			// Ticks here and there drift apart a little: catch up gently, so no step shows. The pilot's moves come
			// bunched (two one tick, none the next), so the lag is averaged first: from the raw lag the speed
			// went up and down a tenth every other tick.
			s.lag += (want - (s.clock + 1) - s.lag) * 0.1;
			s.clock += 1 + Mth.clamp(s.lag * 0.05, -0.1, 0.1);
			// Moves late (the pilot's game or the network stalled): wait at the newest, not run on past it and
			// jump ahead when they come; the averaged lag then catches up over a second or two.
			s.clock = Math.min(s.clock, s.moves.peekLast().tick());
		}
		ShipPayloads.Move a = null, b = null;
		for (ShipPayloads.Move m : s.moves) {
			if (m.tick() <= s.clock) {
				a = m;
			} else {
				b = m;
				break;
			}
		}
		if (a == null) {
			a = s.moves.peekFirst();
		}
		Vec3 at;
		org.joml.Quaternionf q = new org.joml.Quaternionf(a.qx(), a.qy(), a.qz(), a.qw());
		if (b == null || b.tick() == a.tick()) {
			at = new Vec3(a.x(), a.y(), a.z());
		} else {
			double f = Mth.clamp((s.clock - a.tick()) / (b.tick() - a.tick()), 0, 1);
			at = new Vec3(Mth.lerp(f, a.x(), b.x()), Mth.lerp(f, a.y(), b.y()), Mth.lerp(f, a.z(), b.z()));
			q.slerp(new org.joml.Quaternionf(b.qx(), b.qy(), b.qz(), b.qw()), (float) f);
		}
		s.posO = s.pos == null ? at : s.pos;
		s.pos = at;
		s.rotO.set(s.rot);
		s.rot.set(q).normalize();
		return true;
	}

	static void receive(ShipPayloads.Pose pose) {
		Ship s = SHIPS.get(pose.id());
		if (s != null) {
			s.target.set(pose.qx(), pose.qy(), pose.qz(), pose.qw()).normalize();
			s.frontX = pose.frontX();
			s.frontZ = pose.frontZ();
			s.steps = TURN_STEPS;
		}
	}

	/** Who flies changed: the old ship's Box3D body goes. */
	private static void setPiloting(Piloting p) {
		Piloting old = piloting;
		if (old != null && old != p && old.state.body != null) {
			old.state.body.close();
			old.state.body = null;
		}
		piloting = p;
	}

	static void receive(ShipPayloads.Pilot pilot) {
		setPiloting(pilot.id() < 0 ? null : new Piloting(pilot));
		turnYaw = turnPitch = turnRoll = 0;
	}

	static void receive(ShipPayloads.Correct c) {
		Piloting p = piloting;
		if (p != null && p.id == c.id()) {
			if (System.getProperty("minehouse.selftest") != null) {
				org.slf4j.LoggerFactory.getLogger("minehouse-space-client").info("Ship corrected: was {}, now {} {} {}", p.state.pos, c.x(), c.y(), c.z());
			}
			ShipPhysics.State st = p.state;
			st.pos = p.posO = new Vec3(c.x(), c.y(), c.z());
			st.turnTo(new org.joml.Quaternionf(c.qx(), c.qy(), c.qz(), c.qw()));
			st.velocity = Vec3.ZERO;
			st.spin.zero();
		}
	}

	/** A rider's seat on a ship: which ship, and the seat's spot in ship space ({@link ShipPayloads.Crew}). */
	private record Aboard(int ship, Vec3 spot) {
	}

	/** By seat entity id: every seat on the ships in sight. */
	private static final Map<Integer, Aboard> ABOARD = new HashMap<>();

	static void receive(ShipPayloads.Crew c) {
		ABOARD.values().removeIf(a -> a.ship == c.id());
		for (int i = 0; i < c.seats().length; i++) {
			ABOARD.put(c.seats()[i], new Aboard(c.id(), new Vec3(c.spots()[i * 3], c.spots()[i * 3 + 1], c.spots()[i * 3 + 2])));
		}
	}

	static void receive(ShipPayloads.Gone gone) {
		ABOARD.values().removeIf(a -> a.ship == gone.id());
		SHIPS.remove(gone.id());
		ShipDeck.gone(gone.id());
		if (piloting != null && piloting.id == gone.id()) {
			setPiloting(null);
		}
	}

	static void clear() {
		ABOARD.clear();
		SHIPS.clear();
		ShipDeck.clear();
		ridingShip = -1;
		setPiloting(null);
	}

	// ------------------------------------------------------------------ flying it (the pilot's client)

	/** Whether the local player sits at the helm of the ship this client flies. */
	private static boolean atHelm(Minecraft mc) {
		Piloting p = piloting;
		return p != null && mc.player != null && mc.player.getVehicle() != null && mc.player.getVehicle().getId() == p.seat
				&& SHIPS.containsKey(p.id);
	}

	/** At the start of a tick, before anything rides: one step of the ship this client flies. */
	static void predict(Minecraft mc) {
		Piloting p = piloting;
		if (p == null || mc.level == null || mc.player == null) {
			return;
		}
		Ship s = SHIPS.get(p.id);
		if (s == null || !atHelm(mc)) {
			return;
		}
		ShipPhysics.State st = p.state;
		p.posO = st.pos;
		s.rotO.set(st.rot);
		ShipPhysics.Controls c;
		if (demoControls != null) {
			c = demoControls.apply(++predictTicks);
		} else {
			net.minecraft.world.entity.player.Input in = mc.player.input.keyPresses;
			c = new ShipPhysics.Controls(in.forward(), in.backward(), in.left(), in.right(), in.jump(), in.shift() || in.sprint(), turnYaw, turnPitch, turnRoll,
					matchKey != null && matchKey.isDown());
		}
		turnYaw = turnPitch = turnRoll = 0;
		// Space has no pull, the Moon pulls lightly and is a cube (as the server has it).
		ShipPhysics.world(st, mc.level.dimension().identifier().toString());
		Vec3 before = st.pos;
		if (st.body == null && Box3D.available()) {
			int[] parts = s.shape.parts();
			int[] xyz = new int[parts.length / 4 * 3];
			for (int i = 0, j = 0; i + 3 < parts.length; i += 4, j += 3) {
				xyz[j] = parts[i];
				xyz[j + 1] = parts[i + 1];
				xyz[j + 2] = parts[i + 2];
			}
			st.body = new ShipBody(st, xyz);
		}
		ShipPhysics.step(st, c, true, p.power, (at, q) -> fits(mc, s, at, q), TERRAIN);
		if (st.pos.distanceToSqr(before) > 256 * 256) {
			// Over an edge of the Moon onto the next face: no easing from the other face, nor from the quarter turn.
			p.posO = st.pos.subtract(st.velocity);
			s.rotO.set(st.rot);
		}
		s.rot.set(st.rot);
		s.target.set(st.rot);
		s.frontX = st.frontX;
		s.frontZ = st.frontZ;
		s.steps = 0;
		net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.send(
				new ShipPayloads.Control(p.id, st.pos.x, st.pos.y, st.pos.z, st.rot.x, st.rot.y, st.rot.z, st.rot.w));
	}

	/** The client's blocks for Box3D ({@link ShipBody}), as {@link #fits} sees them. */
	private static final ShipBody.Terrain TERRAIN = new ShipBody.Terrain() {
		private final BlockPos.MutableBlockPos cell = new BlockPos.MutableBlockPos();

		@Override
		public boolean boxes(int x, int y, int z, java.util.List<net.minecraft.world.phys.AABB> out) {
			Minecraft mc = Minecraft.getInstance();
			if (mc.level == null || mc.level.isOutsideBuildHeight(y)) {
				return true;
			}
			cell.set(x, y, z);
			if (!mc.level.hasChunkAt(cell)) {
				// In space the ground (a planet) may still be on its way: the server checks.
				return SpaceSky.inSpace(mc);
			}
			BlockState state = mc.level.getBlockState(cell);
			if (!state.isAir()) {
				out.addAll(state.getCollisionShape(mc.level, cell).toAabbs());
			}
			return true;
		}

		@Override
		public String world() {
			Minecraft mc = Minecraft.getInstance();
			return mc.level == null ? "" : mc.level.dimension().identifier().toString();
		}
	};

	/** Like the server's check: every block of the ship in free, loaded space. */
	private static boolean fits(Minecraft mc, Ship s, Vec3 at, org.joml.Quaternionf q) {
		int[] parts = s.shape.parts();
		BlockPos.MutableBlockPos cell = new BlockPos.MutableBlockPos();
		org.joml.Vector3f v = new org.joml.Vector3f();
		for (int i = 0; i + 3 < parts.length; i += 4) {
			q.transform(parts[i], parts[i + 1] + 0.5f, parts[i + 2], v);
			cell.set(Mth.floor(at.x + v.x), Mth.floor(at.y + v.y), Mth.floor(at.z + v.z));
			if (mc.level.isOutsideBuildHeight(cell.getY())) {
				return false;
			}
			if (!mc.level.hasChunkAt(cell)) {
				// In space the ground (a planet) may still be on its way: the server checks.
				if (SpaceSky.inSpace(mc)) {
					continue;
				}
				return false;
			}
			BlockState state = mc.level.getBlockState(cell);
			if (!state.isAir() && !state.getCollisionShape(mc.level, cell).isEmpty()) {
				return false;
			}
		}
		return true;
	}

	/** At the helm the mouse turns the ship, not the view (the view is the ship's). */
	public static boolean steersWithMouse() {
		return atHelm(Minecraft.getInstance());
	}

	/** The mouse moved (as {@code Entity.turn} gets it): sideways turns the ship, or rolls it with R held; up and down pitch it. */
	public static void mouseTurn(double dx, double dy) {
		if (rollKey != null && rollKey.isDown()) {
			turnRoll += (float) dx * 0.15f;
		} else {
			turnYaw += (float) dx * 0.15f;
		}
		turnPitch += (float) dy * 0.15f;
	}

	/**
	 * The pilot's view, after the camera took the player's: looking along the ship's nose from where
	 * they stand on it, its top up, turned with it all the way. Null when not at the helm.
	 */
	public static org.joml.Quaternionf pilotView(float partial, Vec3[] eye) {
		Minecraft mc = Minecraft.getInstance();
		Piloting p = piloting;
		if (p == null || !atHelm(mc)) {
			return null;
		}
		Ship s = SHIPS.get(p.id);
		if (s == null) {
			return null;
		}
		org.joml.Quaternionf q = s.orientation(partial);
		org.joml.Vector3f at = q.transform(new org.joml.Vector3f((float) p.seatAt.x, (float) (p.seatAt.y + EYE), (float) p.seatAt.z));
		eye[0] = p.posO.lerp(p.state.pos, partial).add(at.x, at.y, at.z);
		// The camera looks down its -Z: turned like a player looking along the ship's front, then as the ship is.
		float frontYaw = (float) Math.atan2(-p.state.frontX, p.state.frontZ);
		return q.mul(new org.joml.Quaternionf().rotationY((float) Math.PI - frontYaw));
	}

	/**
	 * After {@code vehicle} placed {@code passenger}: on the ship this client flies, by how much to move
	 * it from there to where the ship is here (the seat and displays follow the server, a moment behind).
	 */
	public static Vec3 riderShift(Entity vehicle, Entity passenger) {
		Piloting p = piloting;
		Ship s = p == null ? null : SHIPS.get(p.id);
		if (s != null) {
			if (vehicle.getId() == p.seat) {
				return p.seatPos().subtract(vehicle.position());
			}
			if (vehicle.getId() == s.shape.root()) {
				return p.state.pos.subtract(vehicle.position());
			}
		}
		return null;
	}

	/**
	 * Riders on any other seat (a passenger here, or someone seen riding): onto their spot on the ship as it
	 * is drawn, once every entity moved this tick. The seat's own moves reach this client a tick or so apart
	 * from the ship's, and the rider trailed it by blocks (Timur 30.11: «пассажир отстаёт от корабля»).
	 */
	private static void placeRiders(Minecraft mc) {
		if (ABOARD.isEmpty()) {
			return;
		}
		for (Player rider : mc.level.players()) {
			if (rider == mc.player && atHelm(mc)) {
				// The pilot here sits where this client flies the ship already (riderShift).
				continue;
			}
			Entity seat = rider.getVehicle();
			Vec3 shift = seat == null ? null : aboardShift(seat);
			if (shift != null) {
				// Where the seat would put the rider (as positionRider does), from where the seat is on the ship:
				// not added to the rider's position, which the seat does not reset every tick (not ticked here).
				Vec3 at = seat.getPassengerRidingPosition(rider).add(shift).subtract(rider.getVehicleAttachmentPoint(seat));
				rider.setPos(at.x, at.y, at.z);
			}
		}
	}

	/** From where {@code vehicle} is to where it is on its ship as drawn, or null for no ship seat. */
	private static Vec3 aboardShift(Entity vehicle) {
		Aboard a = ABOARD.get(vehicle.getId());
		Ship on = a == null ? null : SHIPS.get(a.ship);
		Minecraft mc = Minecraft.getInstance();
		if (on == null || mc.level == null) {
			return null;
		}
		Vec3 at = drawAt(mc, on, 1f);
		if (at == null) {
			return null;
		}
		org.joml.Vector3f v = on.orientation(1f).transform(new org.joml.Vector3f((float) a.spot.x, (float) a.spot.y, (float) a.spot.z));
		Vec3 seat = at.add(v.x, v.y + ShipPhysics.RIDE_DROP, v.z);
		// The seat here can trail the ship by tens of blocks (seen 58 at speed); only far beyond that is it
		// stale (a seat id reused): then leave it to the server.
		return seat.distanceToSqr(vehicle.position()) > 512 * 512 ? null : seat.subtract(vehicle.position());
	}

	/** Where to draw a ship: where this client flies it, or its root display. */
	private static Vec3 drawAt(Minecraft mc, Ship s, float partial) {
		Piloting p = piloting;
		if (p != null && p.id == s.shape.id() && atHelm(mc)) {
			return p.posO.lerp(p.state.pos, partial);
		}
		if (s.pos != null) {
			// From the server's moves, a little behind (glide): smooth whatever the packets do.
			return s.posO.lerp(s.pos, partial);
		}
		Entity root = mc.level.getEntity(s.shape.root());
		return root == null ? null : root.getPosition(partial);
	}

	static int ships() {
		return SHIPS.size();
	}

	/**
	 * For the ride self-test: the local player against the ship they ride (nearest root display), in the ship's own
	 * frame: {offset x, y, z, ship speed (blocks/tick), riding (1/0)}; with the ship moving straight the offset must
	 * stay put, a passenger who trails shows it moving back along the course. Null without a ship near.
	 */
	static double[] rideProbe(Minecraft mc, float partial) {
		if (mc.level == null || mc.player == null) {
			return null;
		}
		Entity best = null;
		Ship ship = null;
		for (Ship s : SHIPS.values()) {
			Entity root = mc.level.getEntity(s.shape.root());
			if (root != null && (best == null || root.distanceToSqr(mc.player) < best.distanceToSqr(mc.player))) {
				best = root;
				ship = s;
			}
		}
		if (best == null) {
			return null;
		}
		Vec3 at = drawAt(mc, ship, partial);
		Vec3 me = mc.player.getPosition(partial);
		org.joml.Vector3f off = ship.orientation(partial).transformInverse(new org.joml.Vector3f((float) (me.x - at.x), (float) (me.y - at.y), (float) (me.z - at.z)));
		// As drawn: a ship that glides shows an even speed from tick to tick, one that jerks does not.
		Vec3 now = drawAt(mc, ship, 1f), before = drawAt(mc, ship, 0f);
		double speed = now == null || before == null ? 0 : now.distanceTo(before);
		Entity v = mc.player.getVehicle();
		Vec3 shift = v == null ? null : aboardShift(v);
		return new double[] { off.x, off.y, off.z, speed, v != null ? 1 : 0, shift == null ? -1 : shift.length(), v == null ? -1 : v.getId() };
	}

	/** For the takeoff self-test: the ship this client flies, {x, y, z, top x, y, z}, or null. */
	static double[] pilotProbe() {
		Piloting p = piloting;
		if (p == null) {
			return null;
		}
		org.joml.Vector3f top = p.state.dir(0, 1, 0);
		if (p.state.body != null && ShipBody.DEBUG) {
			org.slf4j.LoggerFactory.getLogger("minehouse-space-client").info("Box3D: {}", p.state.body.debug);
		}
		return new double[] { p.state.pos.x, p.state.pos.y, p.state.pos.z, top.x, top.y, top.z };
	}

	static String debug() {
		Piloting p = piloting;
		if (p == null) {
			return "not piloting";
		}
		ShipPhysics.State st = p.state;
		org.joml.Vector3f nose = st.dir(st.frontX, 0, st.frontZ), top = st.dir(0, 1, 0);
		return String.format("piloting %d at %.1f %.1f %.1f, heading %.1f, nose %.2f %.2f %.2f, top %.2f %.2f %.2f, at helm %s", p.id, st.pos.x, st.pos.y,
				st.pos.z, st.yaw, nose.x, nose.y, nose.z, top.x, top.y, top.z, atHelm(Minecraft.getInstance()));
	}

	// ------------------------------------------------------------------ the model

	static Ship build(ShipPayloads.Shape shape) {
		Ship ship = new Ship(shape);
		int[] p = shape.parts();
		int n = p.length / 4;
		Map<BlockPos, BlockState> at = new HashMap<>();
		for (int i = 0; i < n; i++) {
			at.put(new BlockPos(p[i * 4], p[i * 4 + 1], p[i * 4 + 2]), Block.stateById(p[i * 4 + 3]));
		}
		Minecraft mc = Minecraft.getInstance();
		BlockStateModelSet models = mc.getModelManager().getBlockStateModelSet();
		RandomSource random = RandomSource.create();
		List<BlockStateModelPart> modelParts = new ArrayList<>();
		BlockState air = Blocks.AIR.defaultBlockState();
		for (int i = 0; i < n; i++) {
			BlockPos rel = new BlockPos(p[i * 4], p[i * 4 + 1], p[i * 4 + 2]);
			BlockState state = at.get(rel);
			ship.radius = Math.max(ship.radius, Math.sqrt(rel.distSqr(BlockPos.ZERO)) + 1);
			if (state.isAir() || drawnApart(state)) {
				continue;
			}
			if (i < shape.displays().length) {
				ship.hidden.add(shape.displays()[i]);
			}
			BlockStateModel model = models.get(state);
			random.setSeed(state.getSeed(rel));
			modelParts.clear();
			model.collectParts(random, modelParts);
			// Block corner in ship space: the ship's position is the middle of the helm's floor.
			float ox = rel.getX() - 0.5f, oy = rel.getY(), oz = rel.getZ() - 0.5f;
			for (BlockStateModelPart part : modelParts) {
				for (Direction dir : DIRS) {
					List<BakedQuad> quads = part.getQuads(dir);
					if (quads.isEmpty()) {
						continue;
					}
					if (dir != null && !Block.shouldRenderFace(state, at.getOrDefault(rel.relative(dir), air), dir)) {
						continue;
					}
					for (BakedQuad quad : quads) {
						BakedQuad.MaterialInfo info = quad.materialInfo();
						int tint = info.isTinted() ? tint(mc, state, info.tintIndex()) : 0xFFFFFF;
						float[] xyzuv = new float[4 * F];
						for (int k = 0; k < 4; k++) {
							var v = quad.position(k);
							long uv = quad.packedUV(k);
							xyzuv[k * F] = ox + v.x();
							xyzuv[k * F + 1] = oy + v.y();
							xyzuv[k * F + 2] = oz + v.z();
							xyzuv[k * F + 3] = UVPair.unpackU(uv);
							xyzuv[k * F + 4] = UVPair.unpackV(uv);
						}
						Quad q = new Quad(xyzuv, shade(tint, quad.direction()), Math.max(info.lightEmission(), state.getLightEmission()));
						(info.layer() == ChunkSectionLayer.TRANSLUCENT ? ship.translucent : ship.solid).add(q);
					}
				}
			}
		}
		return ship;
	}

	/**
	 * Blocks drawn by their block entity's renderer (their block model is empty): the server shows them
	 * as item displays, which stay. Must match Ship.drawnAsItem in the Space mod.
	 */
	static boolean drawnApart(BlockState state) {
		return state.getBlock() instanceof net.minecraft.world.level.block.AbstractChestBlock<?>
				|| state.getBlock() instanceof net.minecraft.world.level.block.ShulkerBoxBlock
				|| state.getBlock() instanceof net.minecraft.world.level.block.BedBlock
				|| state.getBlock() instanceof net.minecraft.world.level.block.SignBlock
				|| state.getBlock() instanceof net.minecraft.world.level.block.AbstractBannerBlock
				|| state.getBlock() instanceof net.minecraft.world.level.block.AbstractSkullBlock
				|| state.getBlock() instanceof net.minecraft.world.level.block.DecoratedPotBlock
				|| state.getBlock() instanceof net.minecraft.world.level.block.BellBlock;
	}

	private static int tint(Minecraft mc, BlockState state, int index) {
		try {
			BlockTintSource source = mc.getBlockColors().getTintSource(state, index);
			return source == null ? 0xFFFFFF : source.color(state) & 0xFFFFFF;
		} catch (RuntimeException e) {
			return 0xFFFFFF;
		}
	}

	/** The terrain's shading by face, baked in (as {@code PortalWindows} does: the entity shader gets one upward normal). */
	private static int shade(int rgb, Direction dir) {
		float s = dir == null ? 1f : switch (dir) {
			case DOWN -> 0.5f;
			case UP -> 1f;
			case NORTH, SOUTH -> 0.8f;
			case WEST, EAST -> 0.6f;
		};
		int r = (int) ((rgb >> 16 & 255) * s), g = (int) ((rgb >> 8 & 255) * s), b = (int) ((rgb & 255) * s);
		return 0xFF000000 | r << 16 | g << 8 | b;
	}

	// ------------------------------------------------------------------ every tick

	static void tick(Minecraft mc) {
		if (mc.level == null) {
			if (!SHIPS.isEmpty()) {
				clear();
			}
			return;
		}
		Piloting p = piloting;
		for (Ship s : SHIPS.values()) {
			if (p != null && p.id == s.shape.id() && atHelm(mc)) {
				continue;
			}
			if (glide(s)) {
				continue;
			}
			s.rotO.set(s.rot);
			if (s.steps > 0) {
				s.rot.slerp(s.target, 1f / s.steps).normalize();
				s.steps--;
			}
		}
		// After the ships moved: riders go where their ship is now, and who walks on one goes with it.
		placeRiders(mc);
		ShipDeck.afterShips(mc);
	}

	/** The ships this client knows, by id. */
	static Map<Integer, Ship> known() {
		return SHIPS;
	}

	/** Where ship {@code s} is drawn at the end of this tick, for walking on it ({@link ShipDeck}). */
	static Vec3 deckPos(Minecraft mc, Ship s) {
		return drawAt(mc, s, 1f);
	}

	/** How ship {@code s} is turned at the end of this tick, as drawn. */
	static org.joml.Quaternionf deckRot(Minecraft mc, Ship s) {
		return s.rot;
	}

	/** The ship displays this model draws instead. */
	public static boolean hidden(Entity e) {
		if (SHIPS.isEmpty()) {
			return false;
		}
		for (Ship s : SHIPS.values()) {
			if (s.hidden.contains(e.getId())) {
				return true;
			}
		}
		return false;
	}

	/**
	 * How to turn a rider's model seen from outside (third person, other players) so it stands on the
	 * ship as it pitches and rolls: the ship's turn without its heading, about the rider's feet. Null
	 * off a ship or on a level one.
	 */
	public static org.joml.Quaternionf riderTilt(Entity rider, float partial) {
		Minecraft mc = Minecraft.getInstance();
		if (SHIPS.isEmpty() || rider.getVehicle() == null) {
			return null;
		}
		Ship s = carrying(mc, rider, partial);
		if (s == null) {
			return null;
		}
		org.joml.Quaternionf q = s.orientation(partial);
		float h = ShipPhysics.heading(q, s.frontX, s.frontZ) * Mth.DEG_TO_RAD;
		// q = Y(-h)·tilt in ship space; in the world that tilt is q·Y(h).
		org.joml.Quaternionf w = q.mul(new org.joml.Quaternionf().rotationY(h));
		return Math.abs(w.w) > 0.99999f ? null : w;
	}

	/** At the helm here: which way the pilot's body faces, along the ship's nose (else NaN). */
	public static float pilotBodyYaw(Entity rider, float partial) {
		Minecraft mc = Minecraft.getInstance();
		if (rider != mc.player || !atHelm(mc)) {
			return Float.NaN;
		}
		Ship s = SHIPS.get(piloting.id);
		return ShipPhysics.noseYaw(s.yaw(partial), s.frontX, s.frontZ);
	}

	/** The ship a rider sits on: the nearest one round its seat, if any. */
	private static Ship carrying(Minecraft mc, Entity rider, float partial) {
		if (rider == mc.player && atHelm(mc)) {
			return SHIPS.get(piloting.id);
		}
		Entity seat = rider.getVehicle();
		if (seat == null || mc.level == null) {
			return null;
		}
		Vec3 at = seat.getPosition(partial);
		Ship best = null;
		double bestD = Double.MAX_VALUE;
		for (Ship s : SHIPS.values()) {
			Entity root = mc.level.getEntity(s.shape.root());
			if (root == null) {
				continue;
			}
			double d = root.getPosition(partial).distanceTo(at);
			if (d <= s.radius + 1 && d < bestD) {
				best = s;
				bestD = d;
			}
		}
		return best;
	}

	/**
	 * Before the camera takes the player's view: riding a ship, the player turns as much as the ship
	 * turned since the last frame, so the view swings round with it.
	 */
	public static void followTurn(Entity camera, float partial) {
		Minecraft mc = Minecraft.getInstance();
		if (!(camera instanceof Player player) || player != mc.player) {
			return;
		}
		Ship s = SHIPS.isEmpty() ? null : carrying(mc, player, partial);
		// The pilot steers with the look: their view is where the ship heads, it must not swing with it.
		if (s == null || atHelm(mc)) {
			ridingShip = -1;
			return;
		}
		float now = s.yaw(partial);
		if (ridingShip == s.shape.id()) {
			float d = Mth.wrapDegrees(now - ridingYaw);
			if (d != 0 && Math.abs(d) < 45) {
				player.setYRot(player.getYRot() + d);
				player.yRotO += d;
				player.setYHeadRot(player.getYHeadRot() + d);
				player.yHeadRotO += d;
			}
		}
		ridingShip = s.shape.id();
		ridingYaw = now;
	}

	// ------------------------------------------------------------------ every frame

	static void submit(LevelRenderContext ctx) {
		Minecraft mc = Minecraft.getInstance();
		if (SHIPS.isEmpty() || mc.level == null) {
			return;
		}
		float partial = mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);
		Vec3 cam = mc.gameRenderer.mainCamera().position();
		PoseStack pose = ctx.poseStack();
		for (Ship s : SHIPS.values()) {
			Vec3 at = drawAt(mc, s, partial);
			if (at == null) {
				continue;
			}
			BlockPos lightAt = BlockPos.containing(at.x, at.y + 0.5, at.z);
			int sky = mc.level.getBrightness(LightLayer.SKY, lightAt);
			// Light up there may not be worked out yet on this client: open sky is full sky light.
			if (sky == 0 && lightAt.getY() >= mc.level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, lightAt.getX(), lightAt.getZ())
					&& mc.level.dimensionType().hasSkyLight()) {
				sky = 15;
			}
			int block = mc.level.getBrightness(LightLayer.BLOCK, lightAt);
			final int skyLight = sky;
			pose.pushPose();
			pose.translate(at.x - cam.x, at.y - cam.y, at.z - cam.z);
			pose.mulPose(new org.joml.Matrix4f().rotate(s.orientation(partial)));
			ctx.submitNodeCollector().submitCustomGeometry(pose, RenderTypes.entityCutoutCull(TextureAtlas.LOCATION_BLOCKS),
					(p, vc) -> draw(p, vc, s.solid, skyLight, block));
			if (!s.translucent.isEmpty()) {
				ctx.submitNodeCollector().submitCustomGeometry(pose, RenderTypes.entityTranslucentCull(TextureAtlas.LOCATION_BLOCKS),
						(p, vc) -> draw(p, vc, s.translucent, skyLight, block));
			}
			pose.popPose();
		}
	}

	private static void draw(PoseStack.Pose p, VertexConsumer vc, List<Quad> quads, int sky, int block) {
		for (Quad q : quads) {
			float[] a = q.xyzuv();
			int light = LightCoordsUtil.pack(Math.max(block, q.emission()), sky);
			for (int i = 0; i < 4; i++) {
				vc.addVertex(p, a[i * F], a[i * F + 1], a[i * F + 2]).setColor(q.color()).setUv(a[i * F + 3], a[i * F + 4])
						.setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(p, 0, 1, 0);
			}
		}
	}
}
