package pro.minehouse.menu.voicechat;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** The voice chat on screen: our mic state at the bottom left, who is talking at the top left. */
final class VoiceHud {
	private VoiceHud() {
	}

	static void extract(GuiGraphicsExtractor g, DeltaTracker delta) {
		if (!VoiceClient.active()) {
			return;
		}
		Minecraft mc = Minecraft.getInstance();

		VoiceSettings s = VoiceSettings.get();
		Microphone mic = VoiceClient.microphone();
		VoiceConnection c = VoiceClient.connection();
		String state;
		if (VoiceClient.muted()) {
			state = "§c🎤 голос выключен модератором";
		} else if (s.deafened) {
			state = "§c🔇 звук голосов выключен";
		} else if (s.micOff) {
			state = "§c🎤✕";
		} else if (c != null && !c.connected()) {
			state = "§e🎤 нет связи с голосовым сервером";
		} else if (mic != null && mic.failure() != null) {
			state = "§e🎤 " + mic.failure();
		} else if (mic != null && mic.talking()) {
			state = "§a🎤";
		} else {
			state = null;
		}
		if (state != null) {
			g.text(mc.font, state, 4, g.guiHeight() - 14, 0xFFFFFFFF, true);
		}

		List<String> talking = new ArrayList<>();
		for (VoicePayloads.Entry e : VoiceClient.players.values()) {
			if (VoiceClient.speaking(e.id())) {
				talking.add(e.name());
			}
		}
		talking.sort(String::compareToIgnoreCase);
		int y = 4;
		for (String name : talking) {
			if (y > 4 + 10 * 8) {
				break;
			}
			g.text(mc.font, "§a🔊 §f" + name, 4, y, 0xFFFFFFFF, true);
			y += 10;
		}
	}
}
