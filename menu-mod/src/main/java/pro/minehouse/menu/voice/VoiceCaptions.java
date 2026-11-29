package pro.minehouse.menu.voice;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.ChatFormatting;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * Translated voice chat subtitles from the server (MineHouse Chat 0.24.0+ {@code VoiceSubtitles}):
 * a line per speaker, stacked above the hotbar, so two people talking at once are both readable.
 * A new line of the same speaker replaces theirs; a line fades out after its time.
 */
public final class VoiceCaptions {
	public record CaptionPayload(String name, String text, int ms) implements CustomPacketPayload {
		public static final Type<CaptionPayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath("minehouse", "voice_caption"));
		public static final StreamCodec<FriendlyByteBuf, CaptionPayload> CODEC = CustomPacketPayload.codec(
				(p, buf) -> {
					buf.writeUtf(p.name, 64);
					buf.writeUtf(p.text, 1024);
					buf.writeVarInt(p.ms);
				}, buf -> new CaptionPayload(buf.readUtf(64), buf.readUtf(1024), buf.readVarInt()));

		@Override
		public Type<CaptionPayload> type() {
			return TYPE;
		}
	}

	private record Line(String text, long until, int ms) {
	}

	private static final int MAX_LINES = 4;
	private static final long FADE_MS = 400;
	/** Above the action bar (vanilla draws it 68 px above the bottom). */
	private static final int BOTTOM_OFFSET = 72;
	private static final int LINE_HEIGHT = 11;

	/** By speaker, in the order they started talking; touched on the render thread only. */
	private static final Map<String, Line> lines = new LinkedHashMap<>();

	private VoiceCaptions() {
	}

	public static void init() {
		PayloadTypeRegistry.clientboundPlay().register(CaptionPayload.TYPE, CaptionPayload.CODEC);
		ClientPlayNetworking.registerGlobalReceiver(CaptionPayload.TYPE, (p, ctx) -> show(p, System.currentTimeMillis()));
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> client.execute(lines::clear));
		HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("minehouse-menu", "voice_captions"), VoiceCaptions::extract);
	}

	static void show(CaptionPayload p, long now) {
		int ms = Math.max(500, p.ms());
		// Keep a speaker who goes on talking in their place; a new speaker goes to the bottom.
		lines.put(p.name(), new Line(p.text(), now + ms, ms));

		while (lines.size() > MAX_LINES) {
			Iterator<String> it = lines.keySet().iterator();
			it.next();
			it.remove();
		}
	}

	private static void extract(GuiGraphicsExtractor g, DeltaTracker delta) {
		if (lines.isEmpty()) {
			return;
		}

		Minecraft mc = Minecraft.getInstance();
		long now = System.currentTimeMillis();
		lines.values().removeIf(line -> line.until() <= now);
		List<Map.Entry<String, Line>> shown = new ArrayList<>(lines.entrySet());
		int y = g.guiHeight() - BOTTOM_OFFSET - shown.size() * LINE_HEIGHT;

		for (Map.Entry<String, Line> entry : shown) {
			Line line = entry.getValue();
			float alpha = Math.min(1f, (line.until() - now) / (float) FADE_MS);
			int a = Math.max(8, Math.round(alpha * 255));
			Component text = Component.literal("🎤 " + entry.getKey()).withStyle(ChatFormatting.GRAY)
					.append(Component.literal(": ").withStyle(ChatFormatting.DARK_GRAY))
					.append(Component.literal(line.text()).withStyle(ChatFormatting.WHITE));
			int w = mc.font.width(text);
			int x = (g.guiWidth() - w) / 2;
			g.fill(x - 3, y - 1, x + w + 3, y + LINE_HEIGHT - 1, (Math.round(alpha * 0x80) << 24));
			g.text(mc.font, text, x, y + 1, (a << 24) | 0xFFFFFF, true);
			y += LINE_HEIGHT;
		}
	}
}
