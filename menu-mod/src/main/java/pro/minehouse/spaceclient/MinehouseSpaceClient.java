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
		ClientPlayNetworking.registerGlobalReceiver(ShipPayloads.Shape.TYPE, (payload, context) -> ShipClient.receive(payload));
		ClientPlayNetworking.registerGlobalReceiver(ShipPayloads.Turn.TYPE, (payload, context) -> ShipClient.receive(payload));
		ClientPlayNetworking.registerGlobalReceiver(ShipPayloads.Gone.TYPE, (payload, context) -> ShipClient.receive(payload));
		ClientPlayNetworking.registerGlobalReceiver(ShipPayloads.Pose.TYPE, (payload, context) -> ShipClient.receive(payload));
		ClientPlayNetworking.registerGlobalReceiver(ShipPayloads.Pilot.TYPE, (payload, context) -> ShipClient.receive(payload));
		ClientPlayNetworking.registerGlobalReceiver(ShipPayloads.Correct.TYPE, (payload, context) -> ShipClient.receive(payload));
		ShipClient.rollKey = net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper.registerKeyMapping(new net.minecraft.client.KeyMapping(
				"key.minehouse.ship_roll", com.mojang.blaze3d.platform.InputConstants.KEY_R, pro.minehouse.menu.wardrobe.Wardrobe.CATEGORY));
		ClientTickEvents.START_CLIENT_TICK.register(ShipClient::predict);
		ClientPlayNetworking.registerGlobalReceiver(ShipPayloads.Lifts.TYPE, (payload, context) -> LiftClient.receive(payload));
		ClientTickEvents.START_CLIENT_TICK.register(LiftClient::tick);
		LiftClient.register();
		ClientPlayNetworking.registerGlobalReceiver(ShipPayloads.GlueBoxes.TYPE, (payload, context) -> GlueClient.receive(payload));
		ClientTickEvents.END_CLIENT_TICK.register(GlueClient::tick);
		LevelRenderEvents.COLLECT_SUBMITS.register(GlueClient::submit);
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
			ShipClient.clear();
			LiftClient.clear();
			GlueClient.clear();
		});
		ClientTickEvents.END_CLIENT_TICK.register(ShipClient::tick);
		LevelRenderEvents.COLLECT_SUBMITS.register(ShipClient::submit);
		LevelRenderEvents.COLLECT_SUBMITS.register(SpaceSky::submit);
		if ("ship".equals(System.getProperty("minehouse.selftest")) || "space".equals(System.getProperty("minehouse.selftest"))) {
			demo();
		}
	}

	/**
	 * -Pselftest=ship -Pjoin=localhost:25565 with space-mod's ./gradlew runShipDemo: a screenshot every two
	 * seconds (ship-N.png), every third from behind, while that server flies the player round.
	 */
	private static void demo() {
		// The pilot's course: forward turning right a while, a whole loop up, a barrel roll to the
		// left, then sliding right while turning back.
		ShipClient.demoControls = t -> {
			int phase = t % 260;
			boolean forward = phase < 200;
			float yaw = phase >= 20 && phase < 50 ? 2f : phase >= 200 && phase < 230 ? -2f : 0;
			float pitch = phase >= 60 && phase < 120 ? -6f : 0;
			float roll = phase >= 140 && phase < 200 ? -6f : 0;
			return new ShipPhysics.Controls(forward, false, false, phase >= 200, false, false, yaw, pitch, roll);
		};
		if ("space".equals(System.getProperty("minehouse.selftest"))) {
			// With space-mod's ./gradlew runShipDemo -Pdemo=space: straight up out of the Overworld, then the server's course.
			ShipClient.demoControls = t -> {
				var level = net.minecraft.client.Minecraft.getInstance().level;
				boolean home = level != null && level.dimension() == net.minecraft.world.level.Level.OVERWORLD;
				return new ShipPhysics.Controls(false, false, false, false, home, false, 0, 0, 0);
			};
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
