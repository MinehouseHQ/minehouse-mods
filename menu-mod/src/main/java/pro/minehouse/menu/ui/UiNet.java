package pro.minehouse.menu.ui;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import pro.minehouse.menu.MinehouseMenu;

/**
 * Server windows (MineHouse Guides {@code ServerUi}): the server describes a window, this mod
 * draws it ({@link UiScreen}) and sends the clicks back. Registering the channels tells the server
 * this client draws them.
 */
public final class UiNet {
	static final String NS = "minehouse-ui";
	/** The newest format this client understands. */
	static final int VERSION = 1;

	public record WindowPayload(String json) implements CustomPacketPayload {
		static final Type<WindowPayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath(NS, "window"));
		static final StreamCodec<FriendlyByteBuf, WindowPayload> CODEC = ByteBufCodecs.stringUtf8(1 << 20).map(WindowPayload::new, WindowPayload::json).cast();

		@Override
		public Type<WindowPayload> type() {
			return TYPE;
		}
	}

	public record ClosePayload(String id) implements CustomPacketPayload {
		static final Type<ClosePayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath(NS, "close"));
		static final StreamCodec<FriendlyByteBuf, ClosePayload> CODEC = ByteBufCodecs.stringUtf8(256).map(ClosePayload::new, ClosePayload::id).cast();

		@Override
		public Type<ClosePayload> type() {
			return TYPE;
		}
	}

	public record ActionPayload(String json) implements CustomPacketPayload {
		static final Type<ActionPayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath(NS, "action"));
		static final StreamCodec<FriendlyByteBuf, ActionPayload> CODEC = ByteBufCodecs.stringUtf8(8192).map(ActionPayload::new, ActionPayload::json).cast();

		@Override
		public Type<ActionPayload> type() {
			return TYPE;
		}
	}

	/** Registered only to tell the server this client draws the player wheel (scene "wheel"). */
	public record WheelFeature() implements CustomPacketPayload {
		static final Type<WheelFeature> TYPE = new Type<>(Identifier.fromNamespaceAndPath(NS, "wheel"));
		static final StreamCodec<FriendlyByteBuf, WheelFeature> CODEC = StreamCodec.unit(new WheelFeature());

		@Override
		public Type<WheelFeature> type() {
			return TYPE;
		}
	}

	/** Registered only to tell the server this client draws event explainers (node "explainer", client 1.40.0+). */
	public record ExplainerFeature() implements CustomPacketPayload {
		static final Type<ExplainerFeature> TYPE = new Type<>(Identifier.fromNamespaceAndPath(NS, "explainer"));
		static final StreamCodec<FriendlyByteBuf, ExplainerFeature> CODEC = StreamCodec.unit(new ExplainerFeature());

		@Override
		public Type<ExplainerFeature> type() {
			return TYPE;
		}
	}

	/** Registered only to tell the server this client draws text fields (node "input", client 1.49.0+). */
	public record InputFeature() implements CustomPacketPayload {
		static final Type<InputFeature> TYPE = new Type<>(Identifier.fromNamespaceAndPath(NS, "input"));
		static final StreamCodec<FriendlyByteBuf, InputFeature> CODEC = StreamCodec.unit(new InputFeature());

		@Override
		public Type<InputFeature> type() {
			return TYPE;
		}
	}

	/** Registered only to tell the server this client draws checkboxes and switches (node "check", client 1.52.0+). */
	public record CheckFeature() implements CustomPacketPayload {
		static final Type<CheckFeature> TYPE = new Type<>(Identifier.fromNamespaceAndPath(NS, "check"));
		static final StreamCodec<FriendlyByteBuf, CheckFeature> CODEC = StreamCodec.unit(new CheckFeature());

		@Override
		public Type<CheckFeature> type() {
			return TYPE;
		}
	}

	/** Registered only to tell the server this client draws timelines and field suggestions (node "timeline", input "suggest", client 1.68.0+). */
	public record TimelineFeature() implements CustomPacketPayload {
		static final Type<TimelineFeature> TYPE = new Type<>(Identifier.fromNamespaceAndPath(NS, "timeline"));
		static final StreamCodec<FriendlyByteBuf, TimelineFeature> CODEC = StreamCodec.unit(new TimelineFeature());

		@Override
		public Type<TimelineFeature> type() {
			return TYPE;
		}
	}

	/** Registered only to tell the server this client draws the hanger rail (panel at "rail", root "frame", client 1.76.0+). */
	public record RailFeature() implements CustomPacketPayload {
		static final Type<RailFeature> TYPE = new Type<>(Identifier.fromNamespaceAndPath(NS, "rail"));
		static final StreamCodec<FriendlyByteBuf, RailFeature> CODEC = StreamCodec.unit(new RailFeature());

		@Override
		public Type<RailFeature> type() {
			return TYPE;
		}
	}

	/** Registered only to tell the server this client turns the camera when the mouse drags over empty space of a window with root "look" (client 1.79.40+). */
	public record LookFeature() implements CustomPacketPayload {
		static final Type<LookFeature> TYPE = new Type<>(Identifier.fromNamespaceAndPath(NS, "look"));
		static final StreamCodec<FriendlyByteBuf, LookFeature> CODEC = StreamCodec.unit(new LookFeature());

		@Override
		public Type<LookFeature> type() {
			return TYPE;
		}
	}

	/** Registered only to tell the server this client draws node "stage", a guide's scene in the window (client 1.79.41+). */
	public record StageFeature() implements CustomPacketPayload {
		static final Type<StageFeature> TYPE = new Type<>(Identifier.fromNamespaceAndPath(NS, "stage"));
		static final StreamCodec<FriendlyByteBuf, StageFeature> CODEC = StreamCodec.unit(new StageFeature());

		@Override
		public Type<StageFeature> type() {
			return TYPE;
		}
	}

	/** A window covered by another screen for a while ({@link UiScreen#stepAway}), or null. */
	static UiScreen away;

	private UiNet() {
	}

	public static void init() {
		PayloadTypeRegistry.clientboundPlay().register(WindowPayload.TYPE, WindowPayload.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(ClosePayload.TYPE, ClosePayload.CODEC);
		PayloadTypeRegistry.serverboundPlay().register(ActionPayload.TYPE, ActionPayload.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(WheelFeature.TYPE, WheelFeature.CODEC);
		ClientPlayNetworking.registerGlobalReceiver(WheelFeature.TYPE, (payload, context) -> {
		});
		PayloadTypeRegistry.clientboundPlay().register(ExplainerFeature.TYPE, ExplainerFeature.CODEC);
		ClientPlayNetworking.registerGlobalReceiver(ExplainerFeature.TYPE, (payload, context) -> {
		});
		PayloadTypeRegistry.clientboundPlay().register(InputFeature.TYPE, InputFeature.CODEC);
		ClientPlayNetworking.registerGlobalReceiver(InputFeature.TYPE, (payload, context) -> {
		});
		PayloadTypeRegistry.clientboundPlay().register(CheckFeature.TYPE, CheckFeature.CODEC);
		ClientPlayNetworking.registerGlobalReceiver(CheckFeature.TYPE, (payload, context) -> {
		});
		PayloadTypeRegistry.clientboundPlay().register(TimelineFeature.TYPE, TimelineFeature.CODEC);
		ClientPlayNetworking.registerGlobalReceiver(TimelineFeature.TYPE, (payload, context) -> {
		});
		PayloadTypeRegistry.clientboundPlay().register(RailFeature.TYPE, RailFeature.CODEC);
		ClientPlayNetworking.registerGlobalReceiver(RailFeature.TYPE, (payload, context) -> {
		});
		PayloadTypeRegistry.clientboundPlay().register(StageFeature.TYPE, StageFeature.CODEC);
		ClientPlayNetworking.registerGlobalReceiver(StageFeature.TYPE, (payload, context) -> {
		});
		PayloadTypeRegistry.clientboundPlay().register(LookFeature.TYPE, LookFeature.CODEC);
		ClientPlayNetworking.registerGlobalReceiver(LookFeature.TYPE, (payload, context) -> {
		});
		net.fabricmc.fabric.api.client.rendering.v1.PictureInPictureRendererRegistry.register(context -> new pro.minehouse.menu.explainer.ExplainerRenderer());
		net.fabricmc.fabric.api.client.rendering.v1.PictureInPictureRendererRegistry.register(context -> new StageRenderer());
		ClientPlayNetworking.registerGlobalReceiver(WindowPayload.TYPE, (payload, context) -> receive(context.client(), payload.json()));
		ClientPlayNetworking.registerGlobalReceiver(ClosePayload.TYPE, (payload, context) -> {
			if (context.client().gui.screen() instanceof UiScreen screen && screen.id().equals(payload.id())) screen.closeByServer();
			else if (away != null && away.id().equals(payload.id())) away.closedAway();
		});
		net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> away = null);
		if ("ui".equals(System.getProperty("minehouse.selftest"))) UiSelfTest.register();
		if ("shop".equals(System.getProperty("minehouse.selftest"))) ShopSelfTest.register();
		if (Boolean.getBoolean("minehouse.guide.demo")) GuideDemo.register();
	}

	/** Shows a window: updates it if it is open, opens it if the server says so. */
	public static void receive(Minecraft client, String raw) {
		JsonObject json;
		try {
			json = JsonParser.parseString(raw).getAsJsonObject();
		} catch (RuntimeException e) {
			MinehouseMenu.LOG.warn("Bad window from the server", e);
			return;
		}
		if (UiTree.num(json, "v", 1) > VERSION) {
			MinehouseMenu.LOG.warn("Window {} is in a newer format ({}) than this client knows ({}); drawing what it can",
					UiTree.str(json, "id", "?"), UiTree.num(json, "v", 1), VERSION);
		}
		String id = UiTree.str(json, "id", "");
		boolean open = json.has("open") && json.get("open").getAsBoolean();
		if (client.gui.screen() instanceof UiScreen screen && screen.id().equals(id)) {
			screen.update(json);
		} else if (away != null && away.id().equals(id) && !away.closedWhileAway()) {
			away.update(json); // shown again when the video ends
		} else if (open) {
			client.gui.setScreen(new UiScreen(json));
		}
	}

	/** Whether the server draws its windows through us (it registered the window channels). */
	public static boolean available() {
		return ClientPlayNetworking.canSend(ActionPayload.TYPE);
	}

	static void send(JsonObject message) {
		if (ClientPlayNetworking.canSend(ActionPayload.TYPE)) {
			ClientPlayNetworking.send(new ActionPayload(message.toString()));
		}
	}
}
