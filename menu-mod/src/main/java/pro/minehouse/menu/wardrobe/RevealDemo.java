package pro.minehouse.menu.wardrobe;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.CameraType;
import net.minecraft.client.Screenshot;

/**
 * Development only (-Dminehouse.reveal.demo=true, as an op on a local server with MineHouse
 * Cosmetics): «Забрать» and «Куплено» of a cosmetic ({@code /cosmetics reveal}, -Dminehouse.reveal.id,
 * luma by default) from the eyes and from behind, screenshots during the spin, then quits.
 */
final class RevealDemo {
	private static int ticks;

	private RevealDemo() {
	}

	static void register() {
		String id = System.getProperty("minehouse.reveal.id", "luma");
		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			if (client.player == null || client.level == null) return;
			ticks++;
			var c = client.player.connection;
			switch (ticks) {
				case 40 -> {
					c.sendCommand("time set day");
					c.sendCommand("weather clear");
					client.player.setXRot(-8);
				}
				case 100 -> c.sendCommand("cosmetics reveal @s " + id + " take");
				case 106, 111, 118, 135 -> Screenshot.grab(client, false);
				case 170 -> client.options.setCameraType(CameraType.THIRD_PERSON_BACK);
				case 180 -> c.sendCommand("cosmetics reveal @s " + id + " buy");
				case 186, 192, 200 -> Screenshot.grab(client, false);
				case 260 -> client.stop();
				default -> {
				}
			}
		});
	}
}
