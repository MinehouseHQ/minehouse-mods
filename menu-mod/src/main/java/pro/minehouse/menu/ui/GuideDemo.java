package pro.minehouse.menu.ui;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;

/**
 * Development only (-Dminehouse.guide.demo=true, {@code ./gradlew runGuideDemoClient}, as an op on a
 * local server with MineHouse Bank and Guides, {@code ./gradlew runServer} in ../bank-mod): opens the
 * guide «Bank: payment terminal», whose caption and buttons come as a server window over the scene,
 * drags the mouse to look around, waits for the next step, closes it with Esc, saves
 * run-guide-demo/screenshots/guide-*.png and quits.
 */
final class GuideDemo {
	private static int ticks;

	private GuideDemo() {
	}

	static void register() {
		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			if (client.player == null || client.level == null) return;
			ticks++;
			var me = client.player;
			var c = me.connection;
			switch (ticks) {
				case 20 -> {
					if (me.isDeadOrDying()) c.send(new net.minecraft.network.protocol.game.ServerboundClientCommandPacket(net.minecraft.network.protocol.game.ServerboundClientCommandPacket.Action.PERFORM_RESPAWN));
				}
				case 40 -> {
					c.sendCommand("time set noon");
					c.sendCommand("weather clear");
					c.sendCommand("difficulty peaceful");
					c.sendCommand("gamerule minehouse:menu_windows true");
				}
				case 60 -> {
					client.gui.hud.getChat().clearMessages(false);
					me.setYRot(0);
					me.setXRot(20);
					c.sendCommand("guide bank-terminal");
				}
				case 140 -> client.gui.toastManager().clear();
				case 150 -> shot(client, "guide-1-panel.png");
				case 155 -> drag(client, 60);
				case 170 -> shot(client, "guide-2-looked-round.png");
				case 175 -> drag(client, -60);
				case 420 -> shot(client, "guide-3-next-step.png");
				case 430 -> {
					if (client.gui.screen() instanceof UiScreen s) s.onClose();
				}
				case 450 -> shot(client, "guide-4-closed.png");
				case 460 -> client.stop();
				default -> {
				}
			}
		});
	}

	/** Holds the left button on empty space under the panel and drags sideways, as a player would. */
	private static void drag(Minecraft client, int dx) {
		if (!(client.gui.screen() instanceof UiScreen s)) {
			pro.minehouse.menu.MinehouseMenu.LOG.info("Guide demo: no window to drag in ({})", client.gui.screen());
			return;
		}
		double x = s.width / 2.0, y = s.height * 0.7;
		MouseButtonInfo left = new MouseButtonInfo(com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT, 0);
		boolean took = s.mouseClicked(new MouseButtonEvent(x, y, left), false);
		boolean moved = false;
		for (int i = 0; i < 6; i++) {
			x += dx / 6.0;
			moved |= s.mouseDragged(new MouseButtonEvent(x, y, left), dx / 6.0, 0);
		}
		pro.minehouse.menu.MinehouseMenu.LOG.info("Guide demo: click taken {}, drag taken {}", took, moved);
		s.mouseReleased(new MouseButtonEvent(x, y, left));
		pro.minehouse.menu.MinehouseMenu.LOG.info("Guide demo: dragged {}, yaw now {}", dx, client.player.getYRot());
	}

	private static void shot(Minecraft client, String name) {
		Screenshot.grab(client.gameDirectory, name, client.gameRenderer.mainRenderTarget(), 1, msg -> {});
	}
}
