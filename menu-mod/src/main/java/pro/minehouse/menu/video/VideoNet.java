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
 *
 * <p>A client from 30.11 on: {@code minehouse-ui:video_seen} {@code {"id","version"}} back to the server once
 * the video was really on screen, so a trailer that failed to load or was closed while loading is
 * shown again next time. Listening on {@code minehouse-ui:video_acks} tells the server we send it.
 *
 * <p>Since 01.12 a video counts as seen once any frame of it was on screen (skipping it with Esc
 * counts too), and it is also remembered on this computer ({@link VideoSeen}): {@code "auto":true}
 * (the server offering it on its own) never replays a version seen here.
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

	/** Never sent: the server only checks that we listen on it (we send {@link SeenPayload}). */
	public record AcksPayload(String json) implements CustomPacketPayload {
		static final Type<AcksPayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath("minehouse-ui", "video_acks"));
		static final StreamCodec<FriendlyByteBuf, AcksPayload> CODEC = ByteBufCodecs.stringUtf8(256).map(AcksPayload::new, AcksPayload::json).cast();

		@Override
		public Type<AcksPayload> type() {
			return TYPE;
		}
	}

	/** The video was watched: {@code {"id","version"}}. */
	public record SeenPayload(String json) implements CustomPacketPayload {
		static final Type<SeenPayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath("minehouse-ui", "video_seen"));
		static final StreamCodec<FriendlyByteBuf, SeenPayload> CODEC = ByteBufCodecs.stringUtf8(512).map(SeenPayload::new, SeenPayload::json).cast();

		@Override
		public Type<SeenPayload> type() {
			return TYPE;
		}
	}

	private VideoNet() {
	}

	public static void init() {
		PayloadTypeRegistry.clientboundPlay().register(VideoPayload.TYPE, VideoPayload.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(AcksPayload.TYPE, AcksPayload.CODEC);
		PayloadTypeRegistry.serverboundPlay().register(SeenPayload.TYPE, SeenPayload.CODEC);
		ClientPlayNetworking.registerGlobalReceiver(VideoPayload.TYPE, (payload, context) -> receive(context.client(), payload.json()));
		ClientPlayNetworking.registerGlobalReceiver(AcksPayload.TYPE, (payload, context) -> { });
	}

	/** The video was on screen: remembered here, and the server is told. */
	static void seen(String id, String version) {
		VideoSeen.put(id, version);
		if (!ClientPlayNetworking.canSend(SeenPayload.TYPE)) return;
		JsonObject o = new JsonObject();
		o.addProperty("id", id);
		o.addProperty("version", version);
		ClientPlayNetworking.send(new SeenPayload(o.toString()));
	}

	static void receive(Minecraft mc, String raw) {
		String id;
		String url;
		boolean play;
		boolean auto;
		try {
			JsonObject json = JsonParser.parseString(raw).getAsJsonObject();
			id = json.get("id").getAsString();
			url = json.get("url").getAsString();
			play = json.has("play") && json.get("play").getAsBoolean();
			auto = json.has("auto") && json.get("auto").getAsBoolean();
		} catch (RuntimeException e) {
			MinehouseMenu.LOG.warn("Bad video message from the server: {}", raw);
			return;
		}
		VideoCache.Job job = VideoCache.ensure(id, url);
		if (job == null || !play) {
			return;
		}
		play(mc, job, auto);
	}

	/** Shows the video now (downloading it first if needed), then puts back what was on screen. */
	static void play(Minecraft mc, VideoCache.Job job, boolean auto) {
		if (auto && job.state == VideoCache.State.READY && VideoSeen.has(job.id, job.meta.version())) {
			seen(job.id, job.meta.version()); // already seen on this computer: only remind the server
			return;
		}
		Screen current = mc.gui.screen();
		if (current instanceof VideoScreen || current instanceof pro.minehouse.menu.intro.IntroScreen) {
			return; // already playing something
		}
		Screen back = current instanceof UiScreen ? current : null;
		if (back instanceof UiScreen window) {
			window.stepAway();
		}
		mc.gui.setScreen(new VideoScreen(job, auto, () -> goBack(mc, back)));
	}

	private static void goBack(Minecraft mc, Screen back) {
		if (back instanceof UiScreen window && window.closedWhileAway()) {
			back = null;
		}
		mc.gui.setScreen(back);
	}
}
