package pro.minehouse.spaceclient;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;

/**
 * A page to read (Space mod's Records): a Stargazers' record found on a planet, or the ship's log. The server sends
 * the text in the player's language, with § colours; it wraps to the window and scrolls with the mouse wheel.
 */
public final class PageScreen extends Screen {
	private final String body;
	private List<FormattedCharSequence> lines = List.of();
	private int scroll;
	private int left, top, w, h;

	public PageScreen(String title, String body) {
		super(Component.literal(title));
		this.body = body;
	}

	@Override
	protected void init() {
		w = Math.min(320, width - 40);
		h = Math.min(220, height - 60);
		left = (width - w) / 2;
		top = (height - h) / 2 + 10;
		List<FormattedCharSequence> all = new ArrayList<>();
		for (String paragraph : body.split("\n", -1)) {
			if (paragraph.isEmpty()) {
				all.add(FormattedCharSequence.EMPTY);
			} else {
				all.addAll(font.split(Component.literal(paragraph), w - 16));
			}
		}
		lines = all;
		scroll = Mth.clamp(scroll, 0, maxScroll());
	}

	private int maxScroll() {
		return Math.max(0, lines.size() * (font.lineHeight + 2) - (h - 16));
	}

	@Override
	public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
		scroll = Mth.clamp(scroll - (int) Math.signum(scrollY) * (font.lineHeight + 2) * 2, 0, maxScroll());
		return true;
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
		g.fill(left - 4, top - 24, left + w + 4, top + h + 4, 0xE0101420);
		g.fill(left - 4, top - 24, left + w + 4, top - 23, 0xFFC8A250);
		g.fill(left - 4, top + h + 3, left + w + 4, top + h + 4, 0xFFC8A250);
		g.centeredText(font, title, width / 2, top - 16, 0xFFE8C877);
		g.enableScissor(left, top, left + w, top + h);
		int y = top + 8 - scroll;
		for (FormattedCharSequence line : lines) {
			if (y > top - font.lineHeight && y < top + h) {
				g.text(font, line, left + 8, y, 0xFFE6E6E6, false);
			}
			y += font.lineHeight + 2;
		}
		g.disableScissor();
		super.extractRenderState(g, mouseX, mouseY, a);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
