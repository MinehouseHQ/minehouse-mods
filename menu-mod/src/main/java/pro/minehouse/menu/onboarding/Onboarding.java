package pro.minehouse.menu.onboarding;

import java.nio.file.Files;
import java.nio.file.Path;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;

import pro.minehouse.menu.MinehouseMenu;
import pro.minehouse.menu.voicechat.VoiceClient;

/**
 * First-join questions (Timur 01.12.2026): does the player want names over other players' heads,
 * and do they want voice chat. One window ({@link OnboardingScreen}) instead of the server's
 * vanilla name tag dialog (minehouse-tweaks {@code Nametags}), shown a few seconds after joining
 * while one of the answers is still missing:
 *
 * <ul>
 * <li>names: the server keeps the choice (it hides the names through team packets) and tells us
 *     on join ({@link OnboardingNet}); unset there = ask;</li>
 * <li>voice: ours, {@code config/minehouse-voice-choice.json}; asked once on the first server that
 *     has MineHouse Voice. Until then voice is on, as before. «Не нужен» = this client never says
 *     hello to the voice server: no microphone, no voices.</li>
 * </ul>
 *
 * <p>Both change later in the same window: V (the voice settings have a «Ники и голос» button, and
 * with voice off V opens this window right away), or the player menu on the server for names.
 */
public final class Onboarding {
	/** Ticks after joining before the window opens: the world has loaded and voice has answered. */
	private static final int DELAY_TICKS = 60;
	/** Stop waiting for a free screen after this long (some other window kept it all the time). */
	private static final int GIVE_UP_TICKS = 20 * 60;

	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

	/** Saved voice answer. */
	static final class Choice {
		/** Null = not asked yet (voice stays on). */
		Boolean voice;
	}

	private static Choice choice;
	/** What the server said about names this session; -1 = the server does not ask (old tweaks). */
	private static int nametags = -1;
	private static int ticksInWorld;
	private static boolean asked;

	private Onboarding() {
	}

	public static void init() {
		OnboardingNet.register();
		ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> client.execute(Onboarding::reset));
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> client.execute(Onboarding::reset));
		ClientTickEvents.END_CLIENT_TICK.register(Onboarding::tick);
		if ("onboarding".equals(System.getProperty("minehouse.selftest"))) {
			OnboardingSelfTest.register();
		}
	}

	private static void reset() {
		nametags = -1;
		ticksInWorld = 0;
		asked = false;
	}

	static void nametagsState(int state) {
		nametags = state;
	}

	/** -1 if this server does not let the client choose names, else {@link OnboardingNet#UNSET}/SHOW/HIDE. */
	static int nametags() {
		return nametags;
	}

	/** Whether voice chat may connect: everyone who has not said «Не нужен». */
	public static boolean voiceWanted() {
		return !Boolean.FALSE.equals(load().voice);
	}

	static boolean voiceAsked() {
		return load().voice != null;
	}

	static void setVoice(boolean on) {
		Choice c = load();
		boolean was = voiceWanted();
		c.voice = on;
		save();
		if (was != on) {
			VoiceClient.setWanted(on);
		}
	}

	static void setNametags(boolean hide) {
		OnboardingNet.choose(hide);
	}

	/** The name/voice window as settings (V with voice off, or the button in the voice settings). */
	public static void openSettings() {
		openSettings(Minecraft.getInstance().gui.screen());
	}

	public static void openSettings(net.minecraft.client.gui.screens.Screen parent) {
		Minecraft.getInstance().gui.setScreen(new OnboardingScreen(parent, false));
	}

	/** Set by the self-test, which has no voice server: show the window as on one. */
	static boolean pretendVoice;

	static boolean voiceAvailable() {
		return pretendVoice || VoiceClient.available();
	}

	private static void tick(Minecraft mc) {
		if (asked || mc.player == null || mc.getConnection() == null) {
			return;
		}
		ticksInWorld++;
		if (ticksInWorld < DELAY_TICKS) {
			return;
		}
		if (ticksInWorld > GIVE_UP_TICKS) {
			asked = true;
			return;
		}
		boolean askNames = nametags == OnboardingNet.UNSET;
		boolean askVoice = voiceAvailable() && !voiceAsked();
		if (!askNames && !askVoice) {
			// Nothing to ask now; voice may still come up later this session (it answers late).
			if (ticksInWorld > DELAY_TICKS * 4) {
				asked = true;
			}
			return;
		}
		if (mc.gui.screen() != null) {
			return; // a server window, the wardrobe trailer, chat: wait until it closes
		}
		asked = true;
		mc.gui.setScreen(new OnboardingScreen(null, true));
	}

	private static synchronized Choice load() {
		if (choice == null) {
			try {
				Path f = file();
				choice = Files.isRegularFile(f) ? GSON.fromJson(Files.readString(f), Choice.class) : null;
			} catch (Exception e) {
				MinehouseMenu.LOG.warn("Onboarding: can't read {}: {}", file(), e.toString());
			}
			if (choice == null) {
				choice = new Choice();
			}
		}
		return choice;
	}

	private static synchronized void save() {
		try {
			Files.writeString(file(), GSON.toJson(load()));
		} catch (Exception e) {
			MinehouseMenu.LOG.warn("Onboarding: can't save {}: {}", file(), e.toString());
		}
	}

	private static Path file() {
		return FabricLoader.getInstance().getConfigDir().resolve("minehouse-voice-choice.json");
	}
}
