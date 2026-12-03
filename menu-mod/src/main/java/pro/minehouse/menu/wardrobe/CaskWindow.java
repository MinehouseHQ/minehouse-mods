package pro.minehouse.menu.wardrobe;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * The window of a cask of the brewery (brewery-mod {@code CaskMenu}) for the client mod. The server still opens an ordinary chest window,
 * with every bottle in a real slot, so moving them about is the game's own and cannot be faked; just before it, it sends this payload, and
 * the next chest window that opens is shown as {@link CaskScreen} (a barrel in a cellar) instead of the grey one.
 */
public final class CaskWindow {
	/** How long the payload stays valid, ms: the window follows it at once. */
	private static final long FRESH = 3000;
	private static long armedAt;
	private static boolean sky;

	public record Payload(int sky) implements CustomPacketPayload {
		static final Type<Payload> TYPE = new Type<>(Identifier.fromNamespaceAndPath("minehouse-brewery", "cask_window"));
		static final StreamCodec<FriendlyByteBuf, Payload> CODEC = CustomPacketPayload.codec(
				(p, buf) -> buf.writeVarInt(p.sky()),
				buf -> new Payload(buf.readVarInt()));

		@Override
		public Type<Payload> type() {
			return TYPE;
		}
	}

	private CaskWindow() {
	}

	static void init() {
		PayloadTypeRegistry.clientboundPlay().register(Payload.TYPE, Payload.CODEC);
		ClientPlayNetworking.registerGlobalReceiver(Payload.TYPE, (p, ctx) -> ctx.client().execute(() -> {
			armedAt = System.currentTimeMillis();
			sky = p.sky() != 0;
		}));
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> armedAt = 0);
	}

	/** True once for the chest window that follows the server's word; false for every other chest. */
	public static boolean take() {
		if (armedAt != 0 && System.currentTimeMillis() - armedAt < FRESH) {
			armedAt = 0;
			return true;
		}
		return false;
	}

	/** Whether the cask stands under the open sky (it ages at half the speed). */
	public static boolean sky() {
		return sky;
	}
}
