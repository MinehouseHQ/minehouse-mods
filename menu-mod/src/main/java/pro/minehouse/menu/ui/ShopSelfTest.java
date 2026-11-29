package pro.minehouse.menu.ui;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;

import pro.minehouse.menu.MinehouseMenu;

/**
 * CI look at the item shop window (MineHouse Cosmetics ShopUi), as the server sends it
 * (selftest/ui-shop.json, ui-shop-gift.json: a set picked, then «В подарок» with the nickname
 * field). xvfb-run ./gradlew runSelftestClient -Pselftest=shop -Psize=1920x1080; with the
 * cosmetics' models as a resource pack in run-selftest-shop/resourcepacks (the CI step builds it
 * from the cosmetics jar) the cards show the real things. Screenshots shop.png and shop-gift.png,
 * prints MINEHOUSE_SHOP_OK.
 */
final class ShopSelfTest {
	private static int ticks;
	private static String problem;

	private ShopSelfTest() {
	}

	static void register() {
		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			if (ticks == 0 && (client.gui.overlay() != null || !(client.gui.screen() instanceof net.minecraft.client.gui.screens.TitleScreen))) return;
			ticks++;
			try {
				if (ticks == 20) {
					UiNet.receive(client, resource("ui-shop.json"));
					if (client.gui.screen() instanceof UiScreen s) s.testMouse = new int[] {1, 1}; // no tooltip over the cards
					else problem = "the shop opens";
				} else if (ticks == 60) {
					shot(client, "shop.png");
				} else if (ticks == 70) {
					UiNet.receive(client, resource("ui-shop-gift.json"));
					if (client.gui.screen() instanceof UiScreen s) s.testMouse = new int[] {1, 1};
					else problem = "the gift view opens";
				} else if (ticks == 80) {
					// The field takes focus once it has been laid out and drawn.
					if (client.gui.screen() instanceof UiScreen s) {
						for (char c : "Steve".toCharArray()) s.charTyped(new net.minecraft.client.input.CharacterEvent(c));
						if (!"Steve".equals(s.fieldText("gift_nick"))) problem = "the nickname field takes the keyboard";
					} else {
						problem = "the gift view opens";
					}
				} else if (ticks == 100) {
					shot(client, "shop-gift.png");
				} else if (ticks == 110) {
					MinehouseMenu.LOG.info(problem == null ? "MINEHOUSE_SHOP_OK" : "MINEHOUSE_SHOP_FAIL: " + problem);
					client.stop();
				}
			} catch (RuntimeException e) {
				MinehouseMenu.LOG.error("MINEHOUSE_SHOP_FAIL", e);
				client.stop();
			}
		});
	}

	private static void shot(Minecraft client, String name) {
		Screenshot.grab(client.gameDirectory, name, client.gameRenderer.mainRenderTarget(), 1,
				msg -> MinehouseMenu.LOG.info("Screenshot: {}", msg.getString()));
	}

	private static String resource(String name) {
		try (InputStream in = ShopSelfTest.class.getResourceAsStream("/selftest/" + name)) {
			return new String(in.readAllBytes(), StandardCharsets.UTF_8);
		} catch (IOException | NullPointerException e) {
			throw new IllegalStateException("no selftest/" + name, e);
		}
	}
}
