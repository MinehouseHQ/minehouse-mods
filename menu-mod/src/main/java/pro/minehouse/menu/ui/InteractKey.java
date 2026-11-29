package pro.minehouse.menu.ui;

import com.mojang.blaze3d.platform.InputConstants;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.EntityHitResult;

import pro.minehouse.menu.wardrobe.Wardrobe;

/**
 * «Колесо взаимодействия»: one key for the wheel at players and pets (Timur 29.11), the right button
 * by default, rebindable in Controls (MineHouse). On the right button the server opens the wheel from
 * the ordinary use click; moved to another key, we tell the server (so the right button is vanilla
 * again) and send the entity under the crosshair on each press. See guides {@code InteractKey}.
 */
public final class InteractKey {
	private static KeyMapping key;
	/** What the server was last told; null: not yet in this connection. */
	private static Boolean sent;

	public record BindPayload(boolean custom) implements CustomPacketPayload {
		static final Type<BindPayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath(UiNet.NS, "interact_bind"));
		static final StreamCodec<FriendlyByteBuf, BindPayload> CODEC = StreamCodec.composite(ByteBufCodecs.BOOL, BindPayload::custom, BindPayload::new);

		@Override
		public Type<BindPayload> type() {
			return TYPE;
		}
	}

	public record PressPayload(int entity) implements CustomPacketPayload {
		static final Type<PressPayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath(UiNet.NS, "interact"));
		static final StreamCodec<FriendlyByteBuf, PressPayload> CODEC = StreamCodec.composite(ByteBufCodecs.VAR_INT, PressPayload::entity, PressPayload::new);

		@Override
		public Type<PressPayload> type() {
			return TYPE;
		}
	}

	private InteractKey() {
	}

	public static void init() {
		PayloadTypeRegistry.serverboundPlay().register(BindPayload.TYPE, BindPayload.CODEC);
		PayloadTypeRegistry.serverboundPlay().register(PressPayload.TYPE, PressPayload.CODEC);
		// The right button, shared with «Use»: both fire, the server tells a use at a player or a pet.
		key = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.minehouse.interact", InputConstants.Type.MOUSE,
				InputConstants.MOUSE_BUTTON_RIGHT, Wardrobe.CATEGORY));
		ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> sent = null);
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> sent = null);
		ClientTickEvents.END_CLIENT_TICK.register(InteractKey::tick);
	}

	/** The wheel is on a key of its own, not the right button. */
	public static boolean custom() {
		return key != null && !key.isDefault();
	}

	private static void tick(Minecraft mc) {
		boolean custom = custom();
		if (mc.getConnection() != null && (sent == null || sent != custom) && ClientPlayNetworking.canSend(BindPayload.TYPE)) {
			ClientPlayNetworking.send(new BindPayload(custom));
			sent = custom;
		}
		while (key.consumeClick()) {
			if (!custom || mc.player == null || mc.gui.screen() != null || !ClientPlayNetworking.canSend(PressPayload.TYPE)) continue;
			if (mc.hitResult instanceof EntityHitResult hit) ClientPlayNetworking.send(new PressPayload(hit.getEntity().getId()));
		}
	}

	/** In the wheel: is this the wheel key (when it isn't the right button)? Held and let go, it picks like the right button. */
	static boolean matches(KeyEvent event) {
		return custom() && key.matches(event);
	}

	static boolean matchesMouse(MouseButtonEvent event) {
		return custom() && key.matchesMouse(event);
	}

	/** The key's name for the hints of the wheel ("@interact" from the server). */
	static String name() {
		return key == null ? "?" : key.getTranslatedKeyMessage().getString();
	}

}
