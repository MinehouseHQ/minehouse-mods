package pro.minehouse.menu.voicechat;

import pro.minehouse.menu.Tr;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import net.fabricmc.loader.api.FabricLoader;

import pro.minehouse.menu.MinehouseMenu;

/** The player's voice settings, {@code config/minehouse-voice.json}. Fields are read from audio threads. */
public final class VoiceSettings {
	public enum Mode {
		VOICE, PUSH_TO_TALK
	}

	/** Where the voice icon sits on screen. */
	public enum Corner {
		BOTTOM_RIGHT("справа внизу", "bottom right"), BOTTOM_LEFT("слева внизу", "bottom left"), TOP_RIGHT("справа вверху", "top right"),
		TOP_LEFT("слева вверху", "top left"),
		/** Centred above the experience bar, between hearts and food (Timur 01.12). */
		ABOVE_HOTBAR("над полоской опыта", "above the experience bar");

		private final String ru;
		private final String en;

		Corner(String ru, String en) {
			this.ru = ru;
			this.en = en;
		}

		public String label() {
			return Tr.s(ru, en);
		}

		boolean right() {
			return this == BOTTOM_RIGHT || this == TOP_RIGHT;
		}

		boolean bottom() {
			return this == BOTTOM_RIGHT || this == BOTTOM_LEFT || this == ABOVE_HOTBAR;
		}

		Corner next() {
			return values()[(ordinal() + 1) % values().length];
		}
	}

	/** Timur 01.12: push-to-talk (Left Alt) unless the player picks voice activation. */
	public volatile Mode mode = Mode.PUSH_TO_TALK;
	/** The player switched the mode themselves; until then it follows our default. */
	public volatile boolean modeChosen;
	/** Voice activation threshold, dBFS. */
	public volatile float thresholdDb = -42f;
	/** 1 = as captured. */
	public volatile float micGain = 1f;
	/** All voices; 1 = normal. */
	public volatile float volume = 1f;
	/** Null or empty = the system default. */
	public volatile String inputDevice = "";
	public volatile String outputDevice = "";
	public volatile boolean micOff;
	public volatile boolean deafened;
	/** By player UUID, 0..2. */
	public Map<String, Float> playerVolume = new HashMap<>();
	/** RNNoise on the microphone (fans, keyboard, street); on unless turned off in the settings. */
	public boolean noiseSuppression = true;
	/** Evens out the mic level (AutoGain); on unless turned off in the settings. */
	public boolean autoGain = true;
	/** The voice icon's corner of the screen. */
	public Corner hudCorner = Corner.BOTTOM_RIGHT;
	public volatile boolean hintShown;

	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static VoiceSettings current;

	private static Path file() {
		return FabricLoader.getInstance().getConfigDir().resolve("minehouse-voice.json");
	}

	public static synchronized VoiceSettings get() {
		if (current == null) {
			try {
				Path f = file();
				current = Files.isRegularFile(f) ? GSON.fromJson(Files.readString(f), VoiceSettings.class) : null;
			} catch (Exception e) {
				MinehouseMenu.LOG.warn("Voice: can't read settings: {}", e.toString());
			}
			if (current == null) {
				current = new VoiceSettings();
			}
			if (current.playerVolume == null) {
				current.playerVolume = new HashMap<>();
			}
			if (current.mode == null || !current.modeChosen) {
				current.mode = Mode.PUSH_TO_TALK; // files from before 01.12 had voice activation as the default
			}
		}
		return current;
	}

	public synchronized void save() {
		try {
			Files.writeString(file(), GSON.toJson(this));
		} catch (Exception e) {
			MinehouseMenu.LOG.warn("Voice: can't save settings: {}", e.toString());
		}
	}

	public float volumeOf(java.util.UUID player) {
		Float v = playerVolume.get(player.toString());
		return v == null ? 1f : v;
	}
}
