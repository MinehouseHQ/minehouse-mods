package pro.minehouse.menu.voicechat;

import java.util.List;

import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;

import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.OptionsScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;

/**
 * "Voice Chat..." in the vanilla Options screen (Timur 01.12): the only way to the voice settings,
 * which have no key of their own, like every vanilla settings page.
 * It goes into the empty row under FOV / Online (in a world the difficulty sits there, then it
 * goes under Music &amp; Sounds' column above Done instead).
 */
final class VoiceOptionsButton {
	private VoiceOptionsButton() {
	}

	static void init() {
		ScreenEvents.AFTER_INIT.register((mc, screen, width, height) -> {
			if (screen instanceof OptionsScreen) {
				add(screen);
			}
		});
	}

	private static AbstractWidget find(List<AbstractWidget> widgets, String key) {
		for (AbstractWidget w : widgets) {
			if (w.getMessage().getContents() instanceof TranslatableContents t && t.getKey().equals(key)) {
				return w;
			}
		}
		return null;
	}

	private static void add(Screen screen) {
		List<AbstractWidget> widgets = Screens.getWidgets(screen);
		AbstractWidget sounds = find(widgets, "options.sounds");
		AbstractWidget skin = find(widgets, "options.skinCustomisation");
		AbstractWidget online = find(widgets, "options.online");
		// The screen can be laid out again (resize, re-init) with our button kept: then the gap row
		// is taken by it, and a second one went to the corner (Timur 01.12, two buttons).
		if (sounds == null || find(widgets, "options.minehouse.voice") != null) {
			return;
		}

		int w = sounds.getWidth(), h = sounds.getHeight();
		int x = skin != null ? skin.getX() : sounds.getX();
		int y;
		if (skin != null && online != null && skin.getY() - online.getBottom() >= h + 4) {
			// The gap row: a wide button across both columns, if nothing is there.
			int gapY = online.getBottom() + (skin.getY() - online.getBottom() - h) / 2;
			int right = sounds.getRight();
			if (free(widgets, x, gapY, right - x, h)) {
				widgets.add(button(screen, x, gapY, right - x, h));
				return;
			}
		}
		// Otherwise at the top right corner, out of the way of everything vanilla.
		y = 6;
		x = screen.width - w / 2 - 6;
		widgets.add(button(screen, x, y, w / 2, h));
	}

	private static boolean free(List<AbstractWidget> widgets, int x, int y, int w, int h) {
		for (AbstractWidget o : widgets) {
			if (o.getX() < x + w && o.getRight() > x && o.getY() < y + h && o.getBottom() > y) {
				return false;
			}
		}
		return true;
	}

	private static Button button(Screen parent, int x, int y, int w, int h) {
		return Button.builder(Component.translatable("options.minehouse.voice"), b -> {
			// Voice turned off in the first-join window: that window is where it is turned on.
			if (pro.minehouse.menu.onboarding.Onboarding.voiceWanted()) {
				VoiceClient.openSettings(parent);
			} else {
				pro.minehouse.menu.onboarding.Onboarding.openSettings(parent);
			}
		})
				.bounds(x, y, w, h).build();
	}
}
