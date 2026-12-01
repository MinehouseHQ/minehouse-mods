package pro.minehouse.menu.voicechat;

import pro.minehouse.menu.Tr;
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
			text = Tr.s("§cголос выключен модератором", "§cvoice muted by a moderator");
		} else if (s.deafened) {
			icon = DEAFENED;
		} else if (s.micOff) {
			icon = MIC_OFF;
		} else if (c != null && !c.connected()) {
			text = Tr.s("§eнет связи с голосовым сервером", "§eno connection to the voice server");
		} else if (mic != null && mic.failure() != null) {
			text = "§e" + mic.failure();
		} else if (mic != null && mic.talking()) {
			icon = SPEAKING;
		}

		// Timur 01.12: just the icon on a transparent background, 16 px, in a corner of the screen
		// (bottom right unless moved in the voice settings). Text, if any, goes towards the middle.
		int size = 16;
		int margin = 4;
		VoiceSettings.Corner corner = s.hudCorner == null ? VoiceSettings.Corner.BOTTOM_RIGHT : s.hudCorner;
		int x = corner.right() ? g.guiWidth() - size - margin : margin;
		int y = corner.bottom() ? g.guiHeight() - size - margin : margin;
		if (corner == VoiceSettings.Corner.ABOVE_HOTBAR) {
			// In the middle column between hearts and food, over the hotbar (22 px), the
			// experience bar (7 px) and the level number over it, when those are shown.
			x = g.guiWidth() / 2 - size / 2;
			int top = g.guiHeight() - 22;
			if (mc.gameMode != null && mc.gameMode.hasExperience()) {
				top -= 7;
				if (mc.player != null && mc.player.experienceLevel > 0) {
					top -= 7;
				}
			}
			y = top - size - 1;
		}
		if (icon != null) {
			g.blit(RenderPipelines.GUI_TEXTURED, icon, x, y, 0f, 0f, size, size, 32, 32, 32, 32, 0xFFFFFFFF);
		}
		if (text != null) {
			int w = mc.font.width(text);
			int tx = corner == VoiceSettings.Corner.ABOVE_HOTBAR ? g.guiWidth() / 2 - w / 2
					: corner.right() ? (icon != null ? x - 4 : x + size) - w : (icon != null ? x + size + 4 : x);
			g.text(mc.font, text, tx, y + size / 2 - 4, 0xFFFFFFFF, true);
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
