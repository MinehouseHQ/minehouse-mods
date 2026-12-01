package pro.minehouse.spaceclient;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;

/** The client half of the Space mod (mods/space-mod): ships drawn as one model, the camera turning with them. */
public final class MinehouseSpaceClient implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		ShipPayloads.register();
		org.slf4j.LoggerFactory.getLogger("minehouse-space-client").info(Box3D.available() ? "Ships fly by Box3D ({})" : "No Box3D here ({}), ships fly the simple way",
				Box3D.available() ? Box3D.platform() : Box3D.whyNot());
		ClientPlayNetworking.registerGlobalReceiver(ShipPayloads.Shape.TYPE, (payload, context) -> ShipClient.receive(payload));
		ClientPlayNetworking.registerGlobalReceiver(ShipPayloads.Turn.TYPE, (payload, context) -> ShipClient.receive(payload));
		ClientPlayNetworking.registerGlobalReceiver(ShipPayloads.Gone.TYPE, (payload, context) -> ShipClient.receive(payload));
		ClientPlayNetworking.registerGlobalReceiver(ShipPayloads.Pose.TYPE, (payload, context) -> ShipClient.receive(payload));
		ClientPlayNetworking.registerGlobalReceiver(ShipPayloads.Pilot.TYPE, (payload, context) -> ShipClient.receive(payload));
		ClientPlayNetworking.registerGlobalReceiver(ShipPayloads.Correct.TYPE, (payload, context) -> ShipClient.receive(payload));
		ClientPlayNetworking.registerGlobalReceiver(ShipPayloads.Crew.TYPE, (payload, context) -> ShipClient.receive(payload));
		ClientPlayNetworking.registerGlobalReceiver(ShipPayloads.Move.TYPE, (payload, context) -> ShipClient.receive(payload));
		ClientPlayNetworking.registerGlobalReceiver(ShipPayloads.OnDeck.TYPE, (payload, context) -> ShipDeck.board(payload.id(), new net.minecraft.world.phys.Vec3(payload.x(), payload.y(), payload.z())));
		ShipClient.rollKey = net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper.registerKeyMapping(new net.minecraft.client.KeyMapping(
				"key.minehouse.ship_roll", com.mojang.blaze3d.platform.InputConstants.KEY_R, pro.minehouse.menu.wardrobe.Wardrobe.CATEGORY));
		ShipClient.matchKey = net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper.registerKeyMapping(new net.minecraft.client.KeyMapping(
				"key.minehouse.ship_match", com.mojang.blaze3d.platform.InputConstants.KEY_X, pro.minehouse.menu.wardrobe.Wardrobe.CATEGORY));
		ClientTickEvents.START_CLIENT_TICK.register(ShipClient::predict);
		ClientPlayNetworking.registerGlobalReceiver(ShipPayloads.Lifts.TYPE, (payload, context) -> LiftClient.receive(payload));
		ClientTickEvents.START_CLIENT_TICK.register(LiftClient::tick);
		LiftClient.register();
		ClientPlayNetworking.registerGlobalReceiver(ShipPayloads.GlueBoxes.TYPE, (payload, context) -> GlueClient.receive(payload));
		ClientTickEvents.END_CLIENT_TICK.register(GlueClient::tick);
		ClientPlayNetworking.registerGlobalReceiver(ShipPayloads.Lod.TYPE, (payload, context) -> SpaceLodClient.receive(payload));
		ClientPlayNetworking.registerGlobalReceiver(ShipPayloads.Page.TYPE, (payload, context) ->
				context.client().gui.setScreen(new PageScreen(payload.title(), payload.body())));
		// The ship's log (Space mod's Records): what you found out on the planets.
		net.minecraft.client.KeyMapping logKey = net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper.registerKeyMapping(new net.minecraft.client.KeyMapping(
				"key.minehouse.ship_log", com.mojang.blaze3d.platform.InputConstants.KEY_N, pro.minehouse.menu.wardrobe.Wardrobe.CATEGORY));
		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			while (logKey.consumeClick()) {
				if (client.player != null && client.gui.screen() == null && ClientPlayNetworking.canSend(ShipPayloads.OpenLog.TYPE)) {
					ClientPlayNetworking.send(new ShipPayloads.OpenLog());
				}
			}
		});
		LevelRenderEvents.COLLECT_SUBMITS.register(GlueClient::submit);
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
			ShipClient.clear();
			LiftClient.clear();
			GlueClient.clear();
			SpaceLodClient.clear();
		});
		ClientTickEvents.END_CLIENT_TICK.register(ShipClient::tick);
		LevelRenderEvents.COLLECT_SUBMITS.register(ShipClient::submit);
		LevelRenderEvents.COLLECT_SUBMITS.register(SpaceSky::submit);
		LevelRenderEvents.COLLECT_SUBMITS.register(LiftClient::submit);
		if ("walk".equals(System.getProperty("minehouse.selftest")) || "fly".equals(System.getProperty("minehouse.selftest"))
				|| "look".equals(System.getProperty("minehouse.selftest"))) {
			walkDemo();
		}
		if ("ship".equals(System.getProperty("minehouse.selftest")) || "space".equals(System.getProperty("minehouse.selftest"))) {
			demo();
		}
		if ("ride".equals(System.getProperty("minehouse.selftest"))) {
			rideDemo();
		}
		if ("deck".equals(System.getProperty("minehouse.selftest"))) {
			// -Pselftest=deck -Pusername=Alex with runShipDemo -Pdemo=deck: walking on the pilot's ship ("Deck N:" lines
			// from ShipDeck), seen from behind for ffmpeg.
			ClientTickEvents.END_CLIENT_TICK.register(client -> {
				if (client.player == null) {
					return;
				}
				if (!client.gui.hud.isHidden()) {
					client.gui.hud.toggle();
				}
				client.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK);
				// Walks to and fro on the deck: a second forward, a second back.
				int t = client.player.tickCount % 20;
				client.options.keyUp.setDown(ShipDeck.deck() >= 0 && t < 10);
				client.options.keyDown.setDown(ShipDeck.deck() >= 0 && t >= 10);
				if (client.player.tickCount % 5 == 0) {
					org.slf4j.LoggerFactory.getLogger("minehouse-space-client").info("Walker {}: deck {}, at {}, ground {}", client.player.tickCount,
							ShipDeck.deck(), client.player.position(), client.player.onGround());
				}
			});
		}
		if ("takeoff".equals(System.getProperty("minehouse.selftest"))) {
			takeoffDemo();
		}
		if ("still".equals(System.getProperty("minehouse.selftest"))) {
			// -Pselftest=still: does nothing, no HUD (to film what the demo server puts in front, e.g. -Pdemo=lift).
			ClientTickEvents.END_CLIENT_TICK.register(client -> {
				if (client.player != null && !client.gui.hud.isHidden()) {
					client.gui.hud.toggle();
				}
			});
		}
	}

	/**
	 * -Pselftest=ride -Pusername=Alex with space-mod's ./gradlew runShipDemo -Pdemo=passenger, after a pilot
	 * (-Pselftest=ship): this client is put on the pilot's ship as a passenger (Timur 30.11: «когда я стою на чужом
	 * корабле, я отстаю»). Every tick it logs "Ride N:" with where it is in the ship's frame (as drawn this frame) and
	 * the ship's speed: a passenger keeping up stays put in that frame. Third person from behind, for ffmpeg.
	 */
	private static void rideDemo() {
		int[] t = { 0 };
		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			if (client.level == null || client.player == null) {
				return;
			}
			int n = ++t[0];
			if (!client.gui.hud.isHidden()) {
				client.gui.hud.toggle();
			}
			client.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK);
			double[] r = ShipClient.rideProbe(client, 1f);
			if (r != null) {
				org.slf4j.LoggerFactory.getLogger("minehouse-space-client").info(String.format(java.util.Locale.ROOT,
						"Ride %d: riding %d, in ship frame (%.3f, %.3f, %.3f), ship speed %.3f, seat %d shift %.2f", n, (int) r[4], r[0], r[1], r[2], r[3], (int) r[6], r[5]));
			}
		});
	}

	/**
	 * -Pselftest=takeoff with space-mod's ./gradlew runShipDemo -Pdemo=takeoff (the ship built on the ground):
	 * a second still, three seconds of thrust up (space), three of nothing, then thrust down (Shift) until it
	 * stands again (Timur 01.12: «почему взлёт всё ещё не как в outer wilds»). Logs "Takeoff N:" every tick with
	 * the ship's height, climb (blocks a tick) and its top; third person from behind, no HUD, for ffmpeg.
	 */
	private static void takeoffDemo() {
		// Ticks 5-20 on the ground: forward, right and a turn, which must not move it (Timur 01.12: «я могу будучи на
		// земле нажать вперёд назад влево вправо»); 20-80 thrust up, forward too from 50 (in the air it flies on).
		ShipClient.demoControls = t -> new ShipPhysics.Controls(t >= 5 && t < 20 || t >= 50 && t < 80, false, false, t >= 5 && t < 20,
				t >= 20 && t < 80, t >= 140, t >= 5 && t < 20 ? 3f : 0, 0, 0);
		double[] last = { Double.NaN };
		int[] n = { 0 };
		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			if (client.level == null || client.player == null) {
				return;
			}
			if (!client.gui.hud.isHidden()) {
				client.gui.hud.toggle();
			}
			client.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK);
			double[] st = ShipClient.pilotProbe();
			// The real Shift too from 140, as a player holds it: once the ship stands, it gets them off (-Pdemo=park).
			client.options.keyShift.setDown(st != null && n[0] >= 140);
			if (st == null) {
				return;
			}
			int i = ++n[0];
			double climb = Double.isNaN(last[0]) ? 0 : st[1] - last[0];
			last[0] = st[1];
			org.slf4j.LoggerFactory.getLogger("minehouse-space-client").info(String.format(java.util.Locale.ROOT,
					"Takeoff %d: x %.3f y %.3f z %.3f, climb %.3f, top %.3f %.3f %.3f", i, st[0], st[1], st[2], climb, st[3], st[4], st[5]));
			if (i >= 260) {
				org.slf4j.LoggerFactory.getLogger("minehouse-space-client").info("MINEHOUSE_SHIP_DEMO_DONE");
				client.stop();
			}
		});
	}

	/**
	 * -Pselftest=ship -Pjoin=localhost:25565 with space-mod's ./gradlew runShipDemo: a screenshot every two
	 * seconds (ship-N.png), every third from behind, while that server flies the player round.
	 */
	private static final int[] FILM_SPACE = { 0 };
	private static final net.minecraft.world.phys.Vec3[] FILM_LAST = { null };
	private static final double[] FILM_SPEED = { 0 };

	/**
	 * -Pselftest=walk -Pjoin=localhost:25565 with space-mod's ./gradlew runShipDemo -Pdemo=walk: put on the
	 * Moon's +x side, walks up it (local yaw 180 is toward the top there), over the edge onto the top and on,
	 * jumping now and then; logs where it is and which face is down. The screen is for ffmpeg (no HUD).
	 */
	private static void walkDemo() {
		int[] t = { 0 };
		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			var pl = client.player;
			if (client.level == null || pl == null || !SpaceSky.inSpace(client)) {
				return;
			}
			if (!client.gui.hud.isHidden()) {
				client.gui.hud.toggle();
			}
			int n = ++t[0];
			int face = Walk.face(pl);
			// -Pselftest=look: stands still on the side (to look at what the server put round them, runShipDemo -Pdemo=walk-things).
			boolean look = "look".equals(System.getProperty("minehouse.selftest"));
			boolean walking = !look && n > 60 && n < 900;
			// -Pselftest=fly: creative flight up off the side, along it, then down onto it again.
			boolean fly = "fly".equals(System.getProperty("minehouse.selftest"));
			if (fly && n == 60) {
				pl.getAbilities().mayfly = true;
				pl.getAbilities().flying = true;
				pl.onUpdateAbilities();
			}
			client.options.keyUp.setDown(walking);
			client.options.keySprint.setDown(false);
			client.options.keyJump.setDown(fly ? n > 60 && n < 100 : walking && pl.horizontalCollision);
			client.options.keyShift.setDown(fly && n > 200 && n < 300);
			if (n == 60) {
				pl.setYRot(180);
				pl.setXRot(look ? 30 : 15);
			}
			client.options.setCameraType(look ? (n < 500 ? net.minecraft.client.CameraType.FIRST_PERSON : net.minecraft.client.CameraType.THIRD_PERSON_BACK) : n % 600 < 450 ? net.minecraft.client.CameraType.THIRD_PERSON_BACK : net.minecraft.client.CameraType.FIRST_PERSON);
			if (n % 10 == 0) {
				org.slf4j.LoggerFactory.getLogger("minehouse-space-client").info("Walk {}: flying {}, face {}, at {}, ground {}, yaw {}, pitch {}, eye {}, camera {} {}, box {}", n, pl.getAbilities().flying, face,
						pl.position(), pl.onGround(), pl.getYRot(), pl.getXRot(), pl.getEyePosition(), client.gameRenderer.mainCamera().position(),
						client.gameRenderer.mainCamera().rotation(), pl.getBoundingBox());
			}
		});
	}

	private static void demo() {
		// The pilot's course: forward turning right a while, a whole loop up, a barrel roll to the
		// left, then sliding right while turning back.
		ShipClient.demoControls = t -> {
			int phase = t % 260;
			boolean forward = phase < 200;
			float yaw = phase >= 20 && phase < 50 ? 2f : phase >= 200 && phase < 230 ? -2f : 0;
			float pitch = phase >= 60 && phase < 120 ? -6f : 0;
			float roll = phase >= 140 && phase < 200 ? -6f : 0;
			// Off the ground first: a grounded ship goes nowhere until thrust up (like Outer Wilds).
			return new ShipPhysics.Controls(forward, false, false, phase >= 200, t < 30, false, yaw, pitch, roll);
		};
		if ("space".equals(System.getProperty("minehouse.selftest"))) {
			// With space-mod's ./gradlew runShipDemo -Pdemo=space: straight up out of the Overworld, then the server's course.
			ShipClient.demoControls = t -> {
				var level = net.minecraft.client.Minecraft.getInstance().level;
				boolean home = level != null && level.dimension() == net.minecraft.world.level.Level.OVERWORLD;
				return new ShipPhysics.Controls(false, false, false, false, home, false, 0, 0, 0);
			};
		}
		if (Boolean.getBoolean("minehouse.space.film")) {
			// Filming: up out of the Overworld, straight at the Moon in space until its side pulls, then let it pull
			// the ship down onto that side; no screenshots, no HUD (write the screen with ffmpeg).
			ShipPhysics.Planets.Body moon = ShipPhysics.Planets.MOON;
			ShipClient.demoControls = t -> {
				var mc = net.minecraft.client.Minecraft.getInstance();
				if (mc.level == null || mc.player == null) {
					return ShipPhysics.Controls.NONE;
				}
				if (mc.level.dimension() == net.minecraft.world.level.Level.OVERWORLD) {
					return new ShipPhysics.Controls(false, false, false, false, true, false, 0, 0, 0);
				}
				// Gently: thrust only while slower than ~12 blocks a second, so the Moon's blocks have time to show up.
				net.minecraft.world.phys.Vec3 at = mc.player.position();
				boolean far = moon.over(at) > moon.reach() - 10 && FILM_SPEED[0] < 0.6;
				return new ShipPhysics.Controls(far, false, false, false, false, false, 0, 0, 0);
			};
			ClientTickEvents.END_CLIENT_TICK.register(client -> {
				if (client.level == null || client.player == null) {
					return;
				}
				if (!client.gui.hud.isHidden()) {
					client.gui.hud.toggle();
				}
				var pl = client.player;
				boolean space = SpaceSky.inSpace(client);
				boolean near = space && moon.over(pl.position()) < moon.reach();
				FILM_SPEED[0] = FILM_LAST[0] == null ? 0 : pl.position().distanceTo(FILM_LAST[0]);
				FILM_LAST[0] = pl.position();
				if (space && !near) {
					// Look at the Moon.
					double dx = moon.x() - pl.getX(), dy = moon.y() - pl.getEyeY(), dz = moon.z() - pl.getZ();
					pl.setYRot((float) Math.toDegrees(Math.atan2(-dx, dz)));
					pl.setXRot((float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz))));
				} else if (!space) {
					pl.setXRot(25f);
				}
				pl.yRotO = pl.getYRot();
				pl.xRotO = pl.getXRot();
				boolean first = space && !near && FILM_SPACE[0]++ > 60;
				client.options.setCameraType(first ? net.minecraft.client.CameraType.FIRST_PERSON : net.minecraft.client.CameraType.THIRD_PERSON_BACK);
			});
			return;
		}
		int[] ticks = { 0 };
		int[] shots = { 0 };
		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			if (client.level == null || client.player == null) {
				return;
			}
			if (++ticks[0] % 40 == 20) {
				// The view for the next shot, set a second ahead so the frame it takes already has it.
				boolean behind = (shots[0] + 1) % 3 == 0;
				client.options.setCameraType(behind ? net.minecraft.client.CameraType.THIRD_PERSON_BACK : net.minecraft.client.CameraType.FIRST_PERSON);
			}
			if (ticks[0] % 40 != 0) {
				return;
			}
			int n = ++shots[0];
			org.slf4j.LoggerFactory.getLogger("minehouse-space-client").info("Ship demo {}: ships {}, riding {}, at {}, yaw {}, {}", n,
					ShipClient.ships(), client.player.getVehicle() != null, client.player.position(), client.player.getYRot(), ShipClient.debug());
			for (net.minecraft.world.entity.Entity e : client.level.entitiesForRendering()) {
				if (e instanceof net.minecraft.world.entity.Display.ItemDisplay item) {
					org.slf4j.LoggerFactory.getLogger("minehouse-space-client").info("  item display {} at {}, riding {}, item {}", e.getId(),
							e.position(), e.getVehicle() == null ? "-" : e.getVehicle().getId(), item.getSlot(0).get());
				}
			}
			net.minecraft.client.Screenshot.grab(client.gameDirectory, System.getProperty("minehouse.selftest") + "-" + n + ".png", client.gameRenderer.mainRenderTarget(), 1,
					msg -> { });
			if (n >= Integer.getInteger("minehouse.ship.shots", "space".equals(System.getProperty("minehouse.selftest")) ? 24 : 12)) {
				org.slf4j.LoggerFactory.getLogger("minehouse-space-client").info("MINEHOUSE_SHIP_DEMO_DONE");
				client.stop();
			}
		});
	}
}
