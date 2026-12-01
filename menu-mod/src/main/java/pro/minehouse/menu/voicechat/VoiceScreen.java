package pro.minehouse.menu.voicechat;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.DoubleFunction;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Voice chat settings: activation, microphone and output devices, volumes, per-player volume. */
final class VoiceScreen extends Screen {
	private final Screen parent;

	VoiceScreen(Screen parent) {
		super(Component.literal("Голосовой чат MineHouse"));
		this.parent = parent;
	}

	@Override
	protected void init() {
		VoiceSettings s = VoiceSettings.get();
		int w = Math.min(310, width - 20);
		int half = (w - 4) / 2;
		int left = (width - w) / 2;
		int y = 34;

		addRenderableWidget(Button.builder(modeLabel(s), b -> {
			s.mode = s.mode == VoiceSettings.Mode.VOICE ? VoiceSettings.Mode.PUSH_TO_TALK : VoiceSettings.Mode.VOICE;
			s.modeChosen = true;
			s.save();
			b.setMessage(modeLabel(s));
		}).bounds(left, y, half, 20).build());
		addRenderableWidget(Button.builder(micLabel(s), b -> {
			s.micOff = !s.micOff;
			s.save();
			VoiceClient.sendState();
			b.setMessage(micLabel(s));
		}).bounds(left + half + 4, y, half, 20).build());
		y += 24;

		addRenderableWidget(slider(left, y, w, (s.thresholdDb + 70) / 70,
				v -> "Порог голоса: " + Math.round(v * 70 - 70) + " дБ", v -> s.thresholdDb = (float) (v * 70 - 70)));
		y += 30; // room for the level meter under it

		addRenderableWidget(slider(left, y, half, s.micGain / 2,
				v -> "Микрофон: " + Math.round(v * 200) + "%", v -> s.micGain = (float) (v * 2)));
		addRenderableWidget(slider(left + half + 4, y, half, s.volume / 2,
				v -> "Голоса: " + Math.round(v * 200) + "%", v -> s.volume = (float) (v * 2)));
		y += 24;

		device(addRenderableWidget(Button.builder(deviceLabel("Микрофон", s.inputDevice), b -> {
			s.inputDevice = next(Microphone.devices(), s.inputDevice);
			s.save();
			device(b, "Микрофон", s.inputDevice);
			VoiceClient.restartAudio();
		}).bounds(left, y, w, 20).build()), "Микрофон", s.inputDevice);
		y += 24;
		device(addRenderableWidget(Button.builder(deviceLabel("Вывод", s.outputDevice), b -> {
			s.outputDevice = next(VoiceOutput.devices(), s.outputDevice);
			s.save();
			device(b, "Вывод", s.outputDevice);
			VoiceClient.restartAudio();
		}).bounds(left, y, w, 20).build()), "Вывод", s.outputDevice);
		y += 24;
		addRenderableWidget(Button.builder(noiseLabel(s), b -> {
			s.noiseSuppression = !s.noiseSuppression;
			s.save();
			b.setMessage(noiseLabel(s));
		}).tooltip(Tooltip.create(Component.literal("Убирает из микрофона шум: вентилятор, клавиатуру, улицу")))
				.bounds(left, y, half, 20).build());
		addRenderableWidget(Button.builder(agcLabel(s), b -> {
			s.autoGain = !s.autoGain;
			s.save();
			b.setMessage(agcLabel(s));
		}).bounds(left + half + 4, y, half, 20).build());
		y += 24;
		addRenderableWidget(Button.builder(cornerLabel(s), b -> {
			s.hudCorner = (s.hudCorner == null ? VoiceSettings.Corner.BOTTOM_RIGHT : s.hudCorner).next();
			s.save();
			b.setMessage(cornerLabel(s));
		}).bounds(left, y, half, 20).build());
		y += 24;
		addRenderableWidget(Button.builder(deafLabel(s), b -> {
			s.deafened = !s.deafened;
			s.save();
			VoiceClient.sendState();
			b.setMessage(deafLabel(s));
		}).bounds(left, y, w, 20).build());
		y += 30;

		List<VoicePayloads.Entry> others = new ArrayList<>(VoiceClient.players.values());
		VoicePayloads.Config c = VoiceClient.config();
		others.removeIf(e -> c != null && e.id() == c.playerId() || VoiceClient.isMusic(e));
		others.sort((a, b) -> a.name().compareToIgnoreCase(b.name()));
		int room = Math.max(0, (height - 30 - y) / 22);
		for (int i = 0; i < Math.min(room * 2, others.size()); i++) {
			VoicePayloads.Entry e = others.get(i);
			UUID id = e.uuid();
			int col = i % 2;
			int row = i / 2;
			addRenderableWidget(slider(left + col * (half + 4), y + row * 22, half, s.volumeOf(id) / 2,
					v -> e.name() + ": " + Math.round(v * 200) + "%", v -> s.playerVolume.put(id.toString(), (float) (v * 2))));
		}

		addRenderableWidget(Button.builder(Component.literal("Готово"), b -> onClose()).bounds(width / 2 - 50, height - 26, 100, 20).build());
		// Names over heads and voice on/off: the first-join window (menu onboarding).
		addRenderableWidget(Button.builder(Component.literal("Ники и голос…"), b -> {
			VoiceSettings.get().save();
			pro.minehouse.menu.onboarding.Onboarding.openSettings(parent);
		}).bounds(left, height - 26, Math.min(100, width / 2 - 56 - left), 20).build());
	}

	@Override
	public void onClose() {
		VoiceSettings.get().save();
		minecraft.gui.setScreen(parent);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
		super.extractRenderState(g, mouseX, mouseY, a);
		g.centeredText(font, title.getString(), width / 2, 10, 0xFFFFFFFF);
		VoiceConnection c = VoiceClient.connection();
		String status = c == null ? "§7Этот сервер без голосового чата"
				: c.connected() ? "§aПодключено§7, пинг " + c.rttMs() + " мс" : "§eНет связи с голосовым сервером (UDP закрыт?)";
		g.centeredText(font, status, width / 2, 21, 0xFFFFFFFF);

		// Microphone level under the threshold slider, with the threshold marked.
		int w = Math.min(310, width - 20);
		int left = (width - w) / 2;
		int y = 34 + 24 + 21;
		Microphone mic = VoiceClient.microphone();
		float db = mic == null ? -100 : mic.levelDb();
		float level = Math.max(0, Math.min(1, (db + 70) / 70));
		float threshold = (VoiceSettings.get().thresholdDb + 70) / 70;
		g.fill(left, y, left + w, y + 5, 0xFF202020);
		g.fill(left, y, left + Math.round(w * level), y + 5, mic != null && mic.talking() ? 0xFF55FF55 : 0xFFAAAAAA);
		int tx = left + Math.round(w * threshold);
		g.fill(tx, y - 1, tx + 1, y + 6, 0xFFFF5555);
	}

	private static Component modeLabel(VoiceSettings s) {
		return Component.literal(s.mode == VoiceSettings.Mode.VOICE ? "Активация: голосом"
				: "Активация: кнопкой (" + VoiceClient.talkKey.getTranslatedKeyMessage().getString() + ")");
	}

	private static Component micLabel(VoiceSettings s) {
		return Component.literal(s.micOff ? "§cМикрофон выключен" : "§aМикрофон включён");
	}

	private static Component deafLabel(VoiceSettings s) {
		return Component.literal(s.deafened ? "§cНе слышу других (включить)" : "Слышу других (выключить звук голосов)");
	}

	/** "OpenAL Soft on Speakers (Realtek…)" → "Speakers (Realtek…)": OpenAL's own prefix says nothing. */
	static String deviceName(String device) {
		if (device == null || device.isEmpty()) {
			return "по умолчанию";
		}
		return device.startsWith("OpenAL Soft on ") ? device.substring("OpenAL Soft on ".length()) : device;
	}

	private static Component deviceLabel(String what, String device) {
		String name = deviceName(device);
		if (name.length() > 40) {
			name = name.substring(0, 39) + "…";
		}
		return Component.literal(what + ": " + name);
	}

	/** The label, and the whole name on hover when it doesn't fit. */
	private static void device(Button b, String what, String device) {
		b.setMessage(deviceLabel(what, device));
		b.setTooltip(Tooltip.create(Component.literal(deviceName(device))));
	}

	/** The next device in the list after {@code current}; "" (system default) goes first. */
	static String next(List<String> devices, String current) {
		List<String> all = new ArrayList<>();
		all.add("");
		all.addAll(devices);
		int i = all.indexOf(current == null ? "" : current);
		return all.get((i + 1) % all.size());
	}

	private static AbstractSliderButton slider(int x, int y, int w, double value, DoubleFunction<String> label, Consumer<Double> set) {
		double v = Math.max(0, Math.min(1, value));
		return new AbstractSliderButton(x, y, w, 20, Component.literal(label.apply(v)), v) {
			@Override
			protected void updateMessage() {
				setMessage(Component.literal(label.apply(value)));
			}

			@Override
			protected void applyValue() {
				set.accept(value);
			}
		};
	}

	private static Component noiseLabel(VoiceSettings s) {
		return Component.literal("Шумодав: " + (s.noiseSuppression ? "вкл" : "выкл"));
	}

	private static Component agcLabel(VoiceSettings s) {
		return Component.literal("Автоусиление: " + (s.autoGain ? "вкл" : "выкл"));
	}

	private static Component cornerLabel(VoiceSettings s) {
		return Component.literal("Иконка: " + (s.hudCorner == null ? VoiceSettings.Corner.BOTTOM_RIGHT : s.hudCorner).label);
	}
}
