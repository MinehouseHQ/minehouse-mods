package pro.minehouse.menu.voicechat;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;

/** The voice chat on screen: our mic state at the bottom left, who is talking at the top left. */
final class VoiceHud {
	private static final Identifier SPEAKING = icon("speaking");
	private static final Identifier MIC_OFF = icon("mic_off");
	private static final Identifier DEAFENED = icon("deafened");

	private static Identifier icon(String name) {
		return Identifier.fromNamespaceAndPath("minehouse-menu", "textures/gui/voice/" + name + ".png");
	}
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
		// Timur 01.12: an icon while you talk, with the mic off, with others muted; none while silent.
		Identifier icon = null;
		String text = null;
		if (VoiceClient.muted()) {
			icon = MIC_OFF;
			text = "§cголос выключен модератором";
		} else if (s.deafened) {
			icon = DEAFENED;
		} else if (s.micOff) {
			icon = MIC_OFF;
		} else if (c != null && !c.connected()) {
			text = "§eнет связи с голосовым сервером";
		} else if (mic != null && mic.failure() != null) {
			text = "§e" + mic.failure();
		} else if (mic != null && mic.talking()) {
			icon = SPEAKING;
		}

		// Timur 01.12: the old one was too small to notice. 32 px on a dark plate, left of the hotbar
		// and the offhand slot (the chat sits higher, at the left edge).
		int size = 32;
		int x = g.guiWidth() / 2 - 91 - 29 - size - 8;
		int y = g.guiHeight() - size - 4;
		if (icon != null) {
			int border = icon == SPEAKING ? 0xFF22C55E : 0xFFEF4444;
			g.fill(x - 3, y - 3, x + size + 3, y + size + 3, border);
			g.fill(x - 2, y - 2, x + size + 2, y + size + 2, 0xD0101014);
			g.blit(RenderPipelines.GUI_TEXTURED, icon, x, y, 0f, 0f, size, size, 32, 32, 32, 32, 0xFFFFFFFF);
		}
		if (text != null) {
			int right = icon != null ? x - 8 : x + size;
			g.text(mc.font, text, right - mc.font.width(text), y + size / 2 - 4, 0xFFFFFFFF, true);
		}

		List<String> talking = new ArrayList<>();
		for (VoicePayloads.Entry e : VoiceClient.players.values()) {
			if (VoiceClient.speaking(e.id()) && !VoiceClient.isMusic(e)) {
				talking.add(e.name());
			}
		}
		talking.sort(String::compareToIgnoreCase);
		int row = 4;
		for (String name : talking) {
			if (row > 4 + 10 * 8) {
				break;
			}
			g.blit(RenderPipelines.GUI_TEXTURED, SPEAKING, 4, row, 0f, 0f, 9, 9, 32, 32, 32, 32, 0xFFFFFFFF);
			g.text(mc.font, name, 15, row + 1, 0xFFFFFFFF, true);
			row += 10;
		}
	}
}
