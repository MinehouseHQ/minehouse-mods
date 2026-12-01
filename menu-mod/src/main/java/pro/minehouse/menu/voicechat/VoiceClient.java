package pro.minehouse.menu.voicechat;

import pro.minehouse.menu.Tr;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import com.mojang.blaze3d.platform.InputConstants;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;

import pro.minehouse.menu.MinehouseMenu;
import pro.minehouse.menu.onboarding.Onboarding;

/**
 * MineHouse voice chat in the client (server: minehouse-server {@code mods/voice-mod}). Dormant
 * until a server with MineHouse Voice answers our hello, so on other servers (and on prod while it
 * still runs Plasmo Voice) the microphone is never opened.
 */
public final class VoiceClient {
	static final KeyMapping.Category CATEGORY = KeyMapping.Category.register(Identifier.fromNamespaceAndPath(MinehouseMenu.MOD_ID, "voice"));

	static KeyMapping muteKey;
	static KeyMapping talkKey;

	/** Everyone in voice on this server, by voice id. */
	static final Map<Integer, VoicePayloads.Entry> players = new ConcurrentHashMap<>();

	private static VoicePayloads.Config config;
	private static VoiceConnection connection;
	private static VoiceOutput output;
	private static Microphone microphone;
	private static boolean helloSent;
	/** When the last hello went out, for asking again when the voice server stops answering. */
	private static long helloAt;

	private VoiceClient() {
	}

	public static void init() {
		PayloadTypeRegistry.serverboundPlay().register(VoicePayloads.Hello.TYPE, VoicePayloads.Hello.CODEC);
		PayloadTypeRegistry.serverboundPlay().register(VoicePayloads.State.TYPE, VoicePayloads.State.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(VoicePayloads.Config.TYPE, VoicePayloads.Config.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(VoicePayloads.Players.TYPE, VoicePayloads.Players.CODEC);

		ClientPlayNetworking.registerGlobalReceiver(VoicePayloads.Config.TYPE, (p, ctx) -> configure(p));
		ClientPlayNetworking.registerGlobalReceiver(VoicePayloads.Players.TYPE, (p, ctx) -> {
			if (p.reset()) {
				players.clear();
			}
			p.remove().forEach(players::remove);
			p.add().forEach(e -> players.put(e.id(), e));
		});
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> stop());
		// Through the proxy a server restart moves us to another server and back without a
		// disconnect: the new server knows nothing of our old id and key, so start over on every join.
		ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> client.execute(VoiceClient::stop));

		muteKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.minehouse.voice_mute", InputConstants.KEY_M, CATEGORY));
		talkKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.minehouse.voice_talk", InputConstants.KEY_LALT, CATEGORY));

		ClientTickEvents.END_CLIENT_TICK.register(VoiceClient::tick);
		VoiceHeads.init();
		VoiceOptionsButton.init();
		HudElementRegistry.addLast(Identifier.fromNamespaceAndPath(MinehouseMenu.MOD_ID, "voice_chat"), VoiceHud::extract);
	}

	static boolean active() {
		return connection != null;
	}

	/** This server has MineHouse Voice and we are in it (for the first-join questions, menu {@code onboarding}). */
	public static boolean available() {
		return active();
	}

	/**
	 * The player turned voice on or off in the first-join window: off drops the connection and
	 * closes the microphone, on says hello again. Hello itself waits for {@link Onboarding#voiceWanted}.
	 */
	public static void setWanted(boolean on) {
		Minecraft.getInstance().execute(() -> {
			stop();
			if (!on && Minecraft.getInstance().player != null) {
				Minecraft.getInstance().player.sendOverlayMessage(Component.literal(Tr.s("§7Голосовой чат выключен", "§7Voice chat is off")));
			}
		});
	}

	public static void openSettings(net.minecraft.client.gui.screens.Screen parent) {
		Minecraft.getInstance().gui.setScreen(new VoiceScreen(parent));
	}

	public static String talkKeyName() {
		return talkKey.getTranslatedKeyMessage().getString();
	}

	/** Where the settings are: no key of their own (Timur 01.12), like every vanilla settings page. */
	public static String settingsPath() {
		return pro.minehouse.menu.Tr.s("Настройки → Голосовой чат", "Options → Voice Chat");
	}

	public static String muteKeyName() {
		return muteKey.getTranslatedKeyMessage().getString();
	}

	public static boolean pushToTalk() {
		return VoiceSettings.get().mode == VoiceSettings.Mode.PUSH_TO_TALK;
	}

	static VoicePayloads.Config config() {
		return config;
	}

	static VoiceConnection connection() {
		return connection;
	}

	static Microphone microphone() {
		return microphone;
	}

	static VoiceOutput output() {
		return output;
	}

	static boolean muted() {
		VoicePayloads.Config c = config;
		return c != null && (c.mutedUntil() < 0 || c.mutedUntil() > System.currentTimeMillis());
	}

	static boolean speaking(int id) {
		VoiceOutput o = output;
		return o != null && o.speaking(id);
	}

	private static void configure(VoicePayloads.Config c) {
		VoicePayloads.Config old = config;
		config = c;
		if (old != null && connection != null && old.playerId() == c.playerId() && Arrays.equals(old.key(), c.key())) {
			return; // only the mute changed
		}
		closeAudio();

		try {
			InetSocketAddress server = new InetSocketAddress(host(c), c.port());
			VoiceSettings s = VoiceSettings.get();
			output = new VoiceOutput(s.outputDevice);
			connection = new VoiceConnection(server, c.playerId(), c.key(), output);
			startMicrophone();
			sendState();
			MinehouseMenu.LOG.info("Voice: connected to {} as #{}", server, c.playerId());

			if (!s.hintShown) {
				s.hintShown = true;
				s.save();
				Minecraft mc = Minecraft.getInstance();
				if (mc.player != null) {
					String talk = talkKey.getTranslatedKeyMessage().getString();
					String mute = muteKey.getTranslatedKeyMessage().getString();
					mc.player.sendSystemMessage(Component.literal(Tr.s(
							"§aГолосовой чат MineHouse включён.§7 Тебя слышат игроки рядом. Говорить: зажми " + talk
									+ ". Настройки: Esc → Настройки → Голосовой чат, выключить микрофон: " + mute,
							"§aMineHouse voice chat is on.§7 Players nearby hear you. Talk: hold " + talk
									+ ". Settings: Esc → Options → Voice chat, mute the microphone: " + mute)));
				}
			}
		} catch (Exception e) {
			MinehouseMenu.LOG.warn("Voice: can't connect", e);
			closeAudio();
		}
	}

	/** The address the server told us, else the one we play through. */
	private static String host(VoicePayloads.Config c) throws Exception {
		if (!c.host().isEmpty()) {
			return c.host();
		}
		Minecraft mc = Minecraft.getInstance();
		SocketAddress remote = mc.getConnection() == null ? null : mc.getConnection().getConnection().getRemoteAddress();
		if (remote instanceof InetSocketAddress inet) {
			InetAddress a = inet.getAddress();
			return a != null ? a.getHostAddress() : inet.getHostString();
		}
		throw new IllegalStateException("no server address");
	}

	static void startMicrophone() {
		if (microphone != null) {
			microphone.close();
		}
		VoiceSettings s = VoiceSettings.get();
		microphone = new Microphone(s.inputDevice, s, () -> talkKey.isDown(),
				() -> !VoiceSettings.get().micOff && !VoiceSettings.get().deafened && !muted() && connection != null,
				(seq, flags, opus, length) -> {
					VoiceConnection c = connection;
					if (c != null) {
						c.sendMic(seq, flags, opus, length);
					}
				});
	}

	/** A device changed in the settings: reopen sound with the same connection settings. */
	static void restartAudio() {
		VoicePayloads.Config c = config;
		closeAudio();
		config = null;
		if (c != null) {
			configure(c);
		}
	}

	static void sendState() {
		if (ClientPlayNetworking.canSend(VoicePayloads.State.TYPE)) {
			VoiceSettings s = VoiceSettings.get();
			ClientPlayNetworking.send(new VoicePayloads.State(s.micOff, s.deafened));
		}
	}

	private static void tick(Minecraft mc) {
		if (mc.getConnection() == null || mc.player == null) {
			return;
		}

		// Silent for 10 s (the voice server restarted, we lost our session): say hello again,
		// the answer brings a new id and key and configure() reconnects.
		VoiceConnection conn = connection;
		long now = System.currentTimeMillis();
		if (helloSent && conn != null && !conn.connected() && now - helloAt > 10_000) {
			helloSent = false;
		}

		if (!helloSent && Onboarding.voiceWanted() && ClientPlayNetworking.canSend(VoicePayloads.Hello.TYPE)) {
			helloSent = true;
			helloAt = now;
			ClientPlayNetworking.send(new VoicePayloads.Hello(VoiceWire.PROTOCOL));
		}

		if (!active()) {
			while (muteKey.consumeClick()) {
				// Not on a voice server: the keys stay free for nothing; swallow presses.
			}
			return;
		}

		while (muteKey.consumeClick()) {
			VoiceSettings s = VoiceSettings.get();
			s.micOff = !s.micOff;
			s.save();
			sendState();
			mc.player.sendOverlayMessage(Component.literal(s.micOff ? Tr.s("§cМикрофон выключен", "§cMicrophone off") : Tr.s("§aМикрофон включён", "§aMicrophone on")));
		}

		Vec3 eye = mc.player.getEyePosition();
		Vec3 f = mc.player.getViewVector(1f);
		double dot = f.y;
		Vec3 up = new Vec3(-f.x * dot, 1 - f.y * dot, -f.z * dot);
		up = up.lengthSqr() < 1e-6 ? new Vec3(0, 0, 1) : up.normalize();

		VoiceOutput o = output;
		if (o != null) {
			o.ears(new VoiceOutput.Ears(eye.x, eye.y, eye.z, (float) f.x, (float) f.y, (float) f.z, (float) up.x, (float) up.y, (float) up.z));
			VoiceSettings s = VoiceSettings.get();
			float voice = s.volume * mc.options.getSoundSourceVolume(SoundSource.VOICE);
			float records = mc.options.getSoundSourceVolume(SoundSource.RECORDS);
			o.gain(s.deafened ? 0f : mc.options.getSoundSourceVolume(SoundSource.MASTER), id -> {
				VoicePayloads.Entry e = players.get(id);
				if (e == null) {
					return voice;
				}
				// A jukebox's own volume (its wheel) on top of "Jukebox/Note Blocks", like a player's on voice.
				return (isMusic(e) ? records : voice) * s.volumeOf(e.uuid());
			});
		}
	}

	/** A music disc playing in a jukebox (minehouse-discs), not a player: names start with ♪. */
	static boolean isMusic(VoicePayloads.Entry e) {
		return e.name().startsWith("\u266A");
	}

	private static void closeAudio() {
		if (microphone != null) {
			microphone.close();
			microphone = null;
		}
		if (connection != null) {
			connection.close();
			connection = null;
		}
		if (output != null) {
			output.close();
			output = null;
		}
	}

	private static void stop() {
		closeAudio();
		config = null;
		helloSent = false;
		players.clear();
	}
}
