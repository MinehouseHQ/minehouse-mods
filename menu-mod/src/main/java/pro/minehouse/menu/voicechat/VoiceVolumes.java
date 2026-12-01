package pro.minehouse.menu.voicechat;

import java.util.UUID;

/**
 * Per-player voice volume for other screens (the player wheel: Timur 01.12, the mouse wheel
 * turns it). The same value as the player's slider in the voice settings (V), 0..200 %.
 */
public final class VoiceVolumes {
	public static final float MAX = 2f;
	public static final float STEP = 0.1f;

	private VoiceVolumes() {
	}

	/** Our voice chat is on in this server. */
	public static boolean available() {
		return VoiceClient.active();
	}

	/** The player talks in voice chat right now. */
	public static boolean speaking(UUID player) {
		for (VoicePayloads.Entry e : VoiceClient.players.values()) {
			if (e.uuid().equals(player)) {
				return VoiceClient.speaking(e.id());
			}
		}
		return false;
	}

	public static float get(UUID player) {
		return VoiceSettings.get().volumeOf(player);
	}

	/** One notch of the mouse wheel; returns the new volume. */
	public static float step(UUID player, double notches) {
		VoiceSettings s = VoiceSettings.get();
		float v = Math.round((s.volumeOf(player) + (float) notches * STEP) * 10) / 10f;
		v = Math.clamp(v, 0f, MAX);
		s.playerVolume.put(player.toString(), v);
		s.save();
		return v;
	}
}
