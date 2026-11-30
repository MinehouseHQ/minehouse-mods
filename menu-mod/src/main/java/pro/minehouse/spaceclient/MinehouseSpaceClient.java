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
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> ShipClient.clear());
		ClientTickEvents.END_CLIENT_TICK.register(ShipClient::tick);
		LevelRenderEvents.COLLECT_SUBMITS.register(ShipClient::submit);
		if ("ship".equals(System.getProperty("minehouse.selftest"))) {
			demo();
		}
	}

	/**
	 * -Pselftest=ship -Pjoin=localhost:25565 with space-mod's ./gradlew runShipDemo: a screenshot every two
	 * seconds (ship-N.png), every third from behind, while that server flies the player round.
	 */
	private static void demo() {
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
			org.slf4j.LoggerFactory.getLogger("minehouse-space-client").info("Ship demo {}: ships {}, riding {}, at {}, yaw {}", n,
					ShipClient.ships(), client.player.getVehicle() != null, client.player.position(), client.player.getYRot());
			for (net.minecraft.world.entity.Entity e : client.level.entitiesForRendering()) {
				if (e instanceof net.minecraft.world.entity.Display.ItemDisplay item) {
					org.slf4j.LoggerFactory.getLogger("minehouse-space-client").info("  item display {} at {}, riding {}, item {}", e.getId(),
							e.position(), e.getVehicle() == null ? "-" : e.getVehicle().getId(), item.getSlot(0).get());
				}
			}
			net.minecraft.client.Screenshot.grab(client.gameDirectory, "ship-" + n + ".png", client.gameRenderer.mainRenderTarget(), 1,
					msg -> { });
			if (n >= Integer.getInteger("minehouse.ship.shots", 12)) {
				org.slf4j.LoggerFactory.getLogger("minehouse-space-client").info("MINEHOUSE_SHIP_DEMO_DONE");
				client.stop();
			}
		});
	}
}
