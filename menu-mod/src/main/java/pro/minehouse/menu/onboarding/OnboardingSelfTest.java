package pro.minehouse.menu.onboarding;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;

import pro.minehouse.menu.MinehouseMenu;

/**
 * xvfb-run ./gradlew runSelftestClient -Pselftest=onboarding: on the title screen, as if a server
 * with MineHouse Voice had not heard the name choice yet, opens the first-join window
 * (onboarding-first.png), then the same window as settings with names hidden (onboarding-settings.png)
 * and with voice off (onboarding-voice-off.png), and prints MINEHOUSE_ONBOARDING_OK.
 */
final class OnboardingSelfTest {
	private static int ticks;
	private static String problem;

	private OnboardingSelfTest() {
	}

	static void register() {
		Onboarding.pretendVoice = true;
		ClientTickEvents.END_CLIENT_TICK.register(OnboardingSelfTest::tick);
	}

	private static void tick(Minecraft mc) {
		if (ticks == 0 && (mc.gui.overlay() != null || !(mc.gui.screen() instanceof TitleScreen))) {
			return;
		}
		ticks++;
		if (ticks == 20) {
			Onboarding.nametagsState(OnboardingNet.UNSET);
			mc.gui.setScreen(new OnboardingScreen(mc.gui.screen(), true));
		} else if (ticks == 50) {
			check(mc.gui.screen() instanceof OnboardingScreen, "the first-join window opens");
			shot(mc, "onboarding-first.png");
		} else if (ticks == 60) {
			mc.gui.screen().onClose();
			check(Onboarding.voiceAsked(), "closing the window answers the voice question");
			check(Onboarding.voiceWanted(), "closing without a choice keeps voice on");
			Onboarding.nametagsState(OnboardingNet.HIDE);
			Onboarding.openSettings(mc.gui.screen());
		} else if (ticks == 90) {
			shot(mc, "onboarding-settings.png");
		} else if (ticks == 100) {
			mc.gui.screen().onClose();
			Onboarding.setVoice(false);
			check(!Onboarding.voiceWanted(), "voice turns off");
			Onboarding.openSettings(mc.gui.screen());
		} else if (ticks == 130) {
			shot(mc, "onboarding-voice-off.png");
		} else if (ticks == 140) {
			mc.gui.screen().onClose();
			Onboarding.setVoice(true);
			MinehouseMenu.LOG.info(problem == null ? "MINEHOUSE_ONBOARDING_OK" : "MINEHOUSE_ONBOARDING_FAIL: " + problem);
			mc.stop();
		}
	}

	private static void check(boolean ok, String what) {
		if (!ok && problem == null) {
			problem = what;
		}
	}

	private static void shot(Minecraft mc, String name) {
		Screenshot.grab(mc.gameDirectory, name, mc.gameRenderer.mainRenderTarget(), 1,
				msg -> MinehouseMenu.LOG.info("Screenshot: {}", msg.getString()));
	}
}
