package pro.minehouse.menu.support;

import com.mojang.blaze3d.platform.InputConstants;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;

import pro.minehouse.menu.MinehouseMenu;
import pro.minehouse.menu.feed.FeedShots;
import pro.minehouse.menu.wardrobe.Wardrobe;

/**
 * Key J «Обращение к команде» (Timur 29.11): takes a screenshot of what is on the screen right now
 * (like F2, so the server offers it to the report) and opens the server's {@code /report} window.
 */
public final class ReportKey {
	private static KeyMapping key;

	private ReportKey() {
	}

	public static void init() {
		key = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.minehouse.report", InputConstants.KEY_J, Wardrobe.CATEGORY));
		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			while (key.consumeClick()) {
				press(client);
			}
		});
	}

	private static void press(Minecraft client) {
		if (client.player == null || client.getConnection() == null) {
			return;
		}
		if (FeedShots.available()) {
			try {
				Screenshot.grab(client.gameDirectory, "report-" + System.currentTimeMillis() + ".png", client.gameRenderer.mainRenderTarget(), 1,
						msg -> {
						});
				FeedShots.taken(client.gameDirectory);
			} catch (RuntimeException e) {
				MinehouseMenu.LOG.warn("Report screenshot failed", e);
			}
		}
		client.getConnection().sendCommand("report");
	}
}
