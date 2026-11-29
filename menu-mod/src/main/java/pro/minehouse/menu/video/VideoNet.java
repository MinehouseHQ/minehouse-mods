package pro.minehouse.menu.video;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import pro.minehouse.menu.MinehouseMenu;
import pro.minehouse.menu.ui.UiScreen;

/**
 * Channel {@code minehouse-ui:video} (client 1.78.0+, MineHouse Cosmetics trailer): the server
 * names a video on the site, the client downloads it once into config/minehouse-videos/ and plays
 * it full screen with the intro player. Registering the channel tells the server this client can.
 *
 * <p>Message: {@code {"id":"cosmetics","url":"https://www.minehouse.pro/trailers/cosmetics/","play":true}}.
 * {@code url} is a folder with {@code video.json} (the intro format: version, fps, gop, frames,
 * width, height, video, audio) and the files it names. {@code play:false} only downloads it ahead.
 * A server window open at the time (the wardrobe) steps away and comes back when the video ends.
 */
public final class VideoNet {
	public record VideoPayload(String json) implements CustomPacketPayload {
		static final Type<VideoPayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath("minehouse-ui", "video"));
		static final StreamCodec<FriendlyByteBuf, VideoPayload> CODEC = ByteBufCodecs.stringUtf8(4096).map(VideoPayload::new, VideoPayload::json).cast();

		@Override
		public Type<VideoPayload> type() {
			return TYPE;
		}
	}

	private VideoNet() {
	}

	public static void init() {
		PayloadTypeRegistry.clientboundPlay().register(VideoPayload.TYPE, VideoPayload.CODEC);
		ClientPlayNetworking.registerGlobalReceiver(VideoPayload.TYPE, (payload, context) -> receive(context.client(), payload.json()));
	}

	static void receive(Minecraft mc, String raw) {
		String id;
		String url;
		boolean play;
		try {
			JsonObject json = JsonParser.parseString(raw).getAsJsonObject();
			id = json.get("id").getAsString();
			url = json.get("url").getAsString();
			play = json.has("play") && json.get("play").getAsBoolean();
		} catch (RuntimeException e) {
			MinehouseMenu.LOG.warn("Bad video message from the server: {}", raw);
			return;
		}
		VideoCache.Job job = VideoCache.ensure(id, url);
		if (job == null || !play) {
			return;
		}
		play(mc, job);
	}

	/** Shows the video now (downloading it first if needed), then puts back what was on screen. */
	static void play(Minecraft mc, VideoCache.Job job) {
		Screen current = mc.gui.screen();
		if (current instanceof VideoScreen || current instanceof pro.minehouse.menu.intro.IntroScreen) {
			return; // already playing something
		}
		Screen back = current instanceof UiScreen ? current : null;
		if (back instanceof UiScreen window) {
			window.stepAway();
		}
		mc.gui.setScreen(new VideoScreen(job, () -> goBack(mc, back)));
	}

	private static void goBack(Minecraft mc, Screen back) {
		if (back instanceof UiScreen window && window.closedWhileAway()) {
			back = null;
		}
		mc.gui.setScreen(back);
	}
}
