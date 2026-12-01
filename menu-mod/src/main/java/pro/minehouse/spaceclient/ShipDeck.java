package pro.minehouse.spaceclient;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.joml.Quaternionf;
import org.joml.Vector3f;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Walking on a ship in flight (Timur 30.11, the idea of Sable): this client collides the player with the ship's
 * blocks in ship space, turned with it, and carries them with the ship while they stand on it or jump about over it.
 * The world's own gravity stays: tip the ship over and you fall off. The server only takes the positions (and does not
 * count it as flying, ShipDeckFloatMixin there). Where a ship is: as {@link ShipClient} draws it (its moves, glided).
 */
public final class ShipDeck {
	/** Where a ship was at the end of a tick: its position and turn. */
	private record Pose(Vec3 pos, Quaternionf rot) {
		Vec3 toLocal(Vec3 world) {
			Vector3f v = rot.transformInverse(new Vector3f((float) (world.x - pos.x), (float) (world.y - pos.y), (float) (world.z - pos.z)));
			return new Vec3(v.x, v.y, v.z);
		}

		Vec3 toWorld(Vec3 local) {
			Vector3f v = rot.transform(new Vector3f((float) local.x, (float) local.y, (float) local.z));
			return pos.add(v.x, v.y, v.z);
		}

		Vec3 dirToLocal(Vec3 d) {
			Vector3f v = rot.transformInverse(new Vector3f((float) d.x, (float) d.y, (float) d.z));
			return new Vec3(v.x, v.y, v.z);
		}

		Vec3 dirToWorld(Vec3 d) {
			Vector3f v = rot.transform(new Vector3f((float) d.x, (float) d.y, (float) d.z));
			return new Vec3(v.x, v.y, v.z);
		}
	}

	/** A ship's blocks as collision boxes in ship space, and all of them together. */
	private record Hull(List<AABB> boxes, AABB bounds) {
	}

	private static final Map<Integer, Hull> HULLS = new HashMap<>();
	private static final Map<Integer, Pose> NOW = new HashMap<>();
	private static final Map<Integer, Pose> BEFORE = new HashMap<>();
	/** The ship the player is on (stands on, or jumped from and is still over), or -1. */
	private static int deck = -1;

	private ShipDeck() {
	}

	/** Where the server put the player on the ship it just lifted, in ship space; set on its first drawn pose. */
	private static Vec3 boarding;

	/** The server says: you walk on this ship (taking off with it under your feet), standing there on it. */
	static void board(int id, Vec3 local) {
		deck = id;
		boarding = local;
		Minecraft mc = Minecraft.getInstance();
		held = mc.player == null ? null : mc.player.position();
		waited = 0;
	}

	/** Ticks held waiting for the ship to be drawn; given up after a few seconds (it never came). */
	private static int waited;

	/** Where the player was told they board, held there (not falling through where the blocks were) until the ship is drawn. */
	private static Vec3 held;

	static void clear() {
		HULLS.clear();
		NOW.clear();
		BEFORE.clear();
		deck = -1;
		boarding = null;
	}

	/** A ship's blocks changed (or it was just lifted): its hull again from its new shape. */
	static void reshaped(int id) {
		HULLS.remove(id);
	}

	static void gone(int id) {
		HULLS.remove(id);
		NOW.remove(id);
		BEFORE.remove(id);
		if (deck == id) {
			deck = -1;
			boarding = null;
		}
	}

	/** Whether the player is on a ship's deck now (for tests). */
	public static int deck() {
		return deck;
	}

	private static Hull hull(ShipClient.Ship s) {
		return HULLS.computeIfAbsent(s.shape.id(), id -> {
			int[] p = s.shape.parts();
			List<AABB> boxes = new ArrayList<>();
			AABB bounds = null;
			for (int i = 0; i + 3 < p.length; i += 4) {
				BlockState state = Block.stateById(p[i + 3]);
				if (state.isAir()) {
					continue;
				}
				int x = p[i], y = p[i + 1], z = p[i + 2];
				// Block corner in ship space: the ship's position is the middle of the helm's floor.
				for (AABB box : state.getCollisionShape(net.minecraft.world.level.EmptyBlockGetter.INSTANCE, BlockPos.ZERO).toAabbs()) {
					boxes.add(box.move(x - 0.5, y, z - 0.5));
				}
				AABB cell = new AABB(x - 0.5, y, z - 0.5, x + 0.5, y + 1, z + 0.5);
				bounds = bounds == null ? cell : bounds.minmax(cell);
			}
			return new Hull(boxes, bounds == null ? new AABB(0, 0, 0, 0, 0, 0) : bounds);
		});
	}

	/**
	 * At the end of a client tick, once the ships moved (ShipClient.tick): first whether the player, who moved this
	 * tick against where the ships were, stands on one; then where every ship is now; then carry the player with
	 * the one they are on, so they move with it before their next step.
	 */
	static void afterShips(Minecraft mc) {
		LocalPlayer player = mc.player;
		if (mc.level == null || player == null) {
			clear();
			return;
		}
		boolean free = !player.isPassenger() && !player.isSpectator();
		if (!free) {
			deck = -1;
			boarding = null;
		} else if (boarding == null) {
			standing(player);
		}
		BEFORE.clear();
		BEFORE.putAll(NOW);
		NOW.clear();
		for (Map.Entry<Integer, ShipClient.Ship> e : ShipClient.known().entrySet()) {
			ShipClient.Ship s = e.getValue();
			Vec3 pos = ShipClient.deckPos(mc, s);
			if (pos != null) {
				NOW.put(e.getKey(), new Pose(pos, new Quaternionf(ShipClient.deckRot(mc, s))));
			}
		}
		if (!free || deck < 0) {
			return;
		}
		Pose before = BEFORE.get(deck), now = NOW.get(deck);
		if (now == null && boarding != null && ++waited > 100) {
			boarding = null;
			held = null;
		}
		if (now == null && boarding != null && held != null) {
			player.setPos(held);
			player.setDeltaMovement(Vec3.ZERO);
			player.resetFallDistance();
		}
		if (now == null) {
			if (!ShipClient.known().containsKey(deck) && boarding == null) {
				deck = -1;
			}
			return;
		}
		if (boarding != null) {
			// Just lifted: the ship may already be drawn some way up; put the player where they stood on it.
			Vec3 at = now.toWorld(boarding);
			boarding = null;
			held = null;
			player.setPos(at);
			player.xo = player.xOld = at.x;
			player.yo = player.yOld = at.y;
			player.zo = player.zOld = at.z;
			player.setDeltaMovement(player.getDeltaMovement().multiply(1, 0, 1));
			player.resetFallDistance();
			return;
		}
		if (before == null) {
			return;
		}
		// Carried: where the player stood on the ship, where the ship is now; turned as the ship turned.
		Vec3 at = now.toWorld(before.toLocal(player.position()));
		Vec3 moved = at.subtract(player.position());
		Vector3f nose0 = before.rot.transform(new Vector3f(0, 0, 1)), nose1 = now.rot.transform(new Vector3f(0, 0, 1));
		float turned = net.minecraft.util.Mth.wrapDegrees((float) Math.toDegrees(Math.atan2(-nose1.x, nose1.z) - Math.atan2(-nose0.x, nose0.z)));
		player.setPos(at);
		player.xo += moved.x;
		player.yo += moved.y;
		player.zo += moved.z;
		player.xOld += moved.x;
		player.yOld += moved.y;
		player.zOld += moved.z;
		player.setYRot(player.getYRot() + turned);
		player.yRotO += turned;
		player.yHeadRot += turned;
		player.yHeadRotO += turned;
		player.yBodyRot += turned;
		player.yBodyRotO += turned;
		if ("deck".equals(System.getProperty("minehouse.selftest")) && player.tickCount % 5 == 0) {
			org.slf4j.LoggerFactory.getLogger("minehouse-space-client").info(String.format(java.util.Locale.ROOT,
					"Deck %d: on it at %s, ground %s, carried %.3f", deck, now.toLocal(player.position()), player.onGround(), moved.length()));
		}
	}

	/** After the player moved: whether they stand on a ship, or are still over the one they were on. */
	private static void standing(LocalPlayer player) {
		for (Map.Entry<Integer, Pose> e : NOW.entrySet()) {
			ShipClient.Ship s = ShipClient.known().get(e.getKey());
			if (s != null && standsOn(player, hull(s), e.getValue())) {
				deck = e.getKey();
				return;
			}
		}
		if (deck >= 0) {
			Pose now = NOW.get(deck);
			ShipClient.Ship s = ShipClient.known().get(deck);
			if (s == null) {
				deck = -1;
			} else if (now != null && !hull(s).bounds.inflate(1.5, 0, 1.5).expandTowards(0, 3, 0).contains(now.toLocal(player.position()))) {
				// Walked off or jumped clear of it.
				deck = -1;
			}
		}
	}

	private static boolean standsOn(LocalPlayer player, Hull h, Pose pose) {
		Vec3 feet = pose.toLocal(player.position());
		if (!h.bounds.inflate(1).contains(feet)) {
			return false;
		}
		AABB under = box(feet, player).move(0, -0.08, 0);
		for (AABB b : h.boxes) {
			if (b.intersects(under)) {
				return true;
			}
		}
		return false;
	}

	/** Like the game's own sweep of a box through shapes: one axis at a time, the biggest move last. */
	private static Vec3 sweep(Vec3 movement, AABB box, List<VoxelShape> shapes) {
		Vec3 done = Vec3.ZERO;
		for (net.minecraft.core.Direction.Axis axis : net.minecraft.core.Direction.axisStepOrder(movement)) {
			double m = movement.get(axis);
			if (m != 0.0) {
				done = done.with(axis, Shapes.collide(axis, box.move(done), shapes, m));
			}
		}
		return done;
	}

	private static AABB box(Vec3 feet, Entity e) {
		double w = e.getBbWidth() / 2;
		return new AABB(feet.x - w, feet.y, feet.z - w, feet.x + w, feet.y + e.getBbHeight(), feet.z + w);
	}

	/**
	 * After the world's collision of the local player's move: the ships' blocks stop it too. Done in each ship's own
	 * space, where its blocks are boxes on its grid, the player a box on the same grid.
	 */
	public static Vec3 collide(Entity e, Vec3 movement) {
		if (NOW.isEmpty() || movement.lengthSqr() == 0) {
			return movement;
		}
		Vec3 result = movement;
		for (Map.Entry<Integer, Pose> entry : NOW.entrySet()) {
			ShipClient.Ship s = ShipClient.known().get(entry.getKey());
			if (s == null) {
				continue;
			}
			Hull h = hull(s);
			Pose pose = entry.getValue();
			Vec3 feet = pose.toLocal(e.position());
			if (h.boxes.isEmpty() || !h.bounds.inflate(2 + result.length()).contains(feet)) {
				continue;
			}
			AABB box = box(feet, e);
			Vec3 local = pose.dirToLocal(result);
			AABB reach = box.expandTowards(local).inflate(1);
			List<VoxelShape> shapes = new ArrayList<>();
			for (AABB b : h.boxes) {
				if (b.intersects(reach) && !b.intersects(box.deflate(1.0E-4))) {
					shapes.add(Shapes.create(b));
				}
			}
			if (shapes.isEmpty()) {
				continue;
			}
			Vec3 hit = sweep(local, box, shapes);
			// Steps and slabs: try it a half block up when the way along the deck is blocked.
			if ((hit.x != local.x || hit.z != local.z) && (e.onGround() || hit.y != local.y && local.y < 0)) {
				Vec3 up = sweep(new Vec3(0, e.maxUpStep(), 0), box, shapes);
				AABB lifted = box.move(up);
				Vec3 along = sweep(new Vec3(local.x, 0, local.z), lifted, shapes);
				Vec3 down = sweep(new Vec3(0, -up.y + Math.min(local.y, 0), 0), lifted.move(along), shapes);
				Vec3 step = up.add(along).add(down);
				if (step.horizontalDistanceSqr() > hit.horizontalDistanceSqr() + 1.0E-6) {
					hit = step;
				}
			}
			if (!hit.equals(local)) {
				result = pose.dirToWorld(hit);
			}
		}
		return result;
	}
}
