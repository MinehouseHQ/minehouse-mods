package pro.minehouse.menu.wardrobe;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;

/**
 * Development only (-Dminehouse.carry.demo=true, as an op on a local server with MineHouse Cosmetics,
 * {@code ./gradlew runCarryDemoClient}): puts on a pet, picks it up ({@code /cosmetics carry}), saves
 * run-carry-demo/screenshots/carry-*.png from the eyes (looking ahead, down, up, walking and turning)
 * and from behind and in front, then quits. Pet id: -Dminehouse.carry.pet (shorokh).
 */
final class CarryDemo {
	private static int ticks;

	private CarryDemo() {
	}

	static void register() {
		String pet = System.getProperty("minehouse.carry.pet", "shorokh");
		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			if (client.player == null || client.level == null) return;
			ticks++;
			var me = client.player;
			var c = me.connection;
			switch (ticks) {
				case 20 -> {
					// A death from an earlier run is saved in the dev world.
					if (me.isDeadOrDying()) c.send(new net.minecraft.network.protocol.game.ServerboundClientCommandPacket(net.minecraft.network.protocol.game.ServerboundClientCommandPacket.Action.PERFORM_RESPAWN));
				}
				case 40 -> {
					c.sendCommand("time set noon");
					c.sendCommand("gamerule advance_time false");
					c.sendCommand("difficulty peaceful");
					c.sendCommand("cosmetics give @s " + pet);
				}
				case 50 -> c.sendCommand("cosmetics wear " + pet);
				case 140 -> c.sendCommand("cosmetics carry @s");
				case 160 -> {
					client.gui.hud.getChat().clearMessages(false);
					me.setYRot(0);
					me.setXRot(0);
				}
				case 180 -> shot(client, "carry-1-ahead.png");
				case 185 -> me.setXRot(45);
				case 200 -> shot(client, "carry-2-down.png");
				case 205 -> me.setXRot(-30);
				case 220 -> shot(client, "carry-3-up.png");
				case 225 -> {
					me.setXRot(10);
					client.options.keyUp.setDown(true);
				}
				case 245 -> shot(client, "carry-4-walking.png");
				case 250 -> client.options.keyUp.setDown(false);
				case 251, 252, 253, 254, 255, 256, 257, 258 -> {
					me.setYRot(me.getYRot() + 12);
					if (ticks == 254) shot(client, "carry-4b-turning.png");
				}
				case 262 -> client.options.setCameraType(CameraType.THIRD_PERSON_BACK);
				case 280 -> shot(client, "carry-5-behind.png");
				case 285 -> client.options.setCameraType(CameraType.THIRD_PERSON_FRONT);
				case 300 -> shot(client, "carry-6-front.png");
				case 301 -> c.sendCommand("cosmetics carry @s turn");
				case 303 -> shot(client, "carry-6b-front-turned.png");
				case 304 -> c.sendCommand("cosmetics carry @s turn");
				case 305 -> {
					client.options.keyUp.setDown(true);
					me.setYRot(me.getYRot() + 70);
				}
				case 318 -> shot(client, "carry-7-front-walking.png");
				case 320 -> {
					client.options.keyUp.setDown(false);
					client.options.setCameraType(CameraType.FIRST_PERSON);
				}
				case 325 -> client.options.keyJump.setDown(true);
				case 351 -> client.options.keyJump.setDown(false);
				case 380 -> c.sendCommand("cosmetics carry @s");
				case 400 -> shot(client, "carry-8-put-down.png");
				case 410 -> client.stop();
				default -> {
					// Jumping in place, every tick: the pet must bob smoothly, not jitter.
					if (ticks > 325 && ticks <= 350) shot(client, String.format("jump-%02d.png", ticks - 325));
				}
			}
		});
	}

	private static void shot(Minecraft client, String name) {
		Screenshot.grab(client.gameDirectory, name, client.gameRenderer.mainRenderTarget(), 1, msg -> {});
	}
}
