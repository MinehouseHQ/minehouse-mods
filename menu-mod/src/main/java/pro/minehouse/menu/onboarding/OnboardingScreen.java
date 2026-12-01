package pro.minehouse.menu.onboarding;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import pro.minehouse.menu.Tr;
import pro.minehouse.menu.voicechat.VoiceClient;

/**
 * «Ники и голос»: the first-join questions ({@code first}) and, later, the same window as settings.
 * Each question is two buttons, the chosen one marked; «Готово» (or Esc) applies what is marked,
 * so closing it without touching anything keeps names shown and voice on.
 */
final class OnboardingScreen extends Screen {
	private static final int ROW_GAP = 10;

	private final Screen parent;
	private final boolean first;
	private final boolean namesRow;
	private final boolean voiceRow;
	private final int namesBefore;
	private boolean hideNames;
	private boolean voiceOn;
	private boolean applied;

	/** Text blocks drawn by {@link #extractRenderState}, laid out in {@link #init}. */
	private record Text(List<FormattedCharSequence> lines, int x, int y, int color) {
	}

	private final List<Text> texts = new ArrayList<>();

	OnboardingScreen(Screen parent, boolean first) {
		super(Component.literal(first ? Tr.s("Добро пожаловать на MineHouse!", "Welcome to MineHouse!")
				: Tr.s("Ники и голосовой чат", "Names and voice chat")));
		this.parent = parent;
		this.first = first;
		this.namesBefore = Onboarding.nametags();
		this.namesRow = namesBefore >= 0;
		this.voiceRow = !first || Onboarding.voiceAvailable() || !Onboarding.voiceWanted();
		this.hideNames = namesBefore == OnboardingNet.HIDE;
		this.voiceOn = Onboarding.voiceWanted();
	}

	@Override
	protected void init() {
		// Measure once, then lay out again centred (the title sits 18 px above).
		int tall = layout(0);
		clearWidgets();
		layout(Math.max(24, (height - tall + 18) / 2));
	}

	/** Builds the window from {@code y}; returns its height. */
	private int layout(int top) {
		texts.clear();
		pairs.clear();
		int w = Math.min(340, width - 24);
		int left = (width - w) / 2;
		int half = (w - 6) / 2;
		int y = top;

		y = paragraph(first
				? Tr.s("Два вопроса, и можно играть. Передумать: клавиша " + VoiceClient.settingsKeyName() + ".",
						"Two questions and you're in. Change it later: press " + VoiceClient.settingsKeyName() + ".")
				: Tr.s("Выбор сохраняется сразу после «Готово».", "Saved when you press «Done»."), left, y, w, 0xFFAAAAAA) + ROW_GAP;

		if (namesRow) {
			y = paragraph(Tr.s("Показывать ники над головами других игроков?", "Show names over other players' heads?"), left, y, w, 0xFFFFFFFF) + 2;
			y = paragraph(Tr.s("Без ников мир чище. Подсмотреть ник: ПКМ по игроку.",
					"Cleaner without them. Right-click a player to peek."),
					left, y, w, 0xFFAAAAAA) + 4;
			Button show = Button.builder(Component.empty(), b -> hideNames = false).bounds(left, y, half, 20).build();
			Button hide = Button.builder(Component.empty(), b -> hideNames = true).bounds(left + half + 6, y, half, 20).build();
			pair(show, hide, () -> !hideNames, Tr.s("Показывать", "Show"), Tr.s("Скрыть", "Hide"));
			y += 20 + ROW_GAP;
		} else if (!first) {
			y = paragraph(Tr.s("На этом сервере ники над игроками не настраиваются.", "Names over players can't be changed on this server."),
					left, y, w, 0xFFAAAAAA) + ROW_GAP;
		}

		if (voiceRow) {
			y = paragraph(Tr.s("Пользоваться голосовым чатом?", "Use voice chat?"), left, y, w, 0xFFFFFFFF) + 2;
			y = paragraph(Tr.s("Голоса игроков рядом. «Не нужен»: без микрофона и голосов.",
					"Players nearby. «No thanks»: no mic and no voices."),
					left, y, w, 0xFFAAAAAA) + 4;
			Button on = Button.builder(Component.empty(), b -> voiceOn = true).bounds(left, y, half, 20).build();
			Button off = Button.builder(Component.empty(), b -> voiceOn = false).bounds(left + half + 6, y, half, 20).build();
			pair(on, off, () -> voiceOn, Tr.s("Включить", "Turn on"), Tr.s("Не нужен", "No thanks"));
			y += 20 + 6;
			keysY = y;
			y += 2 * 11 + 2 + ROW_GAP;
		}

		int buttons = y;
		if (!first && voiceOn && Onboarding.voiceAvailable()) {
			addRenderableWidget(Button.builder(Component.literal(Tr.s("Настройки голоса…", "Voice settings…")), b -> {
				apply();
				VoiceClient.openSettings(parent);
			}).bounds(left, buttons, half, 20).build());
			addRenderableWidget(Button.builder(Component.literal(Tr.s("Готово", "Done")), b -> onClose()).bounds(left + half + 6, buttons, half, 20).build());
		} else {
			addRenderableWidget(Button.builder(Component.literal(Tr.s("Готово", "Done")), b -> onClose()).bounds(width / 2 - 60, buttons, 120, 20).build());
		}
		this.left = left;
		this.w = w;
		return buttons + 20 - top;
	}

	private int keysY = -1;
	private int left;
	private int w;

	/** Two buttons of one question: the chosen one is marked; labels follow the choice every frame. */
	private record Pair(Button a, Button b, BooleanSupplier aChosen, String aLabel, String bLabel) {
		void refresh() {
			boolean onA = aChosen.getAsBoolean();
			a.setMessage(Component.literal(onA ? "§a● " + aLabel : "§7○ " + aLabel));
			b.setMessage(Component.literal(onA ? "§7○ " + bLabel : "§a● " + bLabel));
		}
	}

	private final List<Pair> pairs = new ArrayList<>();

	private void pair(Button a, Button b, BooleanSupplier aChosen, String aLabel, String bLabel) {
		Pair p = new Pair(a, b, aChosen, aLabel, bLabel);
		p.refresh();
		pairs.add(p);
		addRenderableWidget(a);
		addRenderableWidget(b);
	}

	private int paragraph(String text, int x, int y, int width, int color) {
		List<FormattedCharSequence> lines = font.split(Component.literal(text), width);
		texts.add(new Text(lines, x, y, color));
		return y + lines.size() * 11;
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
		for (Pair p : pairs) {
			p.refresh();
		}
		super.extractRenderState(g, mouseX, mouseY, a);
		int top = texts.isEmpty() ? 34 : texts.get(0).y();
		g.centeredText(font, title.getString(), width / 2, top - 18, 0xFFFFFF55);
		for (Text t : texts) {
			int y = t.y();
			for (FormattedCharSequence line : t.lines()) {
				g.text(font, line, t.x(), y, t.color(), false);
				y += 11;
			}
		}
		if (voiceRow && keysY >= 0) {
			if (voiceOn) {
				g.fill(left, keysY - 3, left + w, keysY + 2 * 11 + 1, 0x60000000);
				String talk = VoiceClient.pushToTalk()
						? Tr.s("§fГоворить:§7 зажми §e" + VoiceClient.talkKeyName(), "§fTalk:§7 hold §e" + VoiceClient.talkKeyName())
						: Tr.s("§fГоворить:§7 просто говори (§e" + VoiceClient.talkKeyName() + "§7 — рация)",
								"§fTalk:§7 just speak (§e" + VoiceClient.talkKeyName() + "§7 for push-to-talk)");
				g.text(font, talk, left + 6, keysY, 0xFFFFFFFF, false);
				g.text(font, Tr.s("§fНастройки:§e " + VoiceClient.settingsKeyName() + "§7 · §fвыключить микрофон:§e " + VoiceClient.muteKeyName(),
						"§fSettings:§e " + VoiceClient.settingsKeyName() + "§7 · §fmute the mic:§e " + VoiceClient.muteKeyName()), left + 6, keysY + 11, 0xFFFFFFFF, false);
			} else {
				g.text(font, Tr.s("§7Включить потом: клавиша §e", "§7Turn it on later: press §e") + VoiceClient.settingsKeyName(),
						left + 6, keysY, 0xFFFFFFFF, false);
			}
		}
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	private void apply() {
		if (applied) {
			return;
		}
		applied = true;
		if (namesRow && (namesBefore == OnboardingNet.UNSET || hideNames != (namesBefore == OnboardingNet.HIDE))) {
			Onboarding.setNametags(hideNames);
		}
		if (voiceRow) {
			Onboarding.setVoice(voiceOn);
		}
	}

	@Override
	public void onClose() {
		apply();
		minecraft.gui.setScreen(parent);
	}
}
