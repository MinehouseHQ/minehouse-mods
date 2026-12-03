package pro.minehouse.menu.wardrobe;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * The stirring game of the brewery (brewery-mod {@code StirGame}): a line across the middle of the screen with a mark at each end,
 * a green zone on it and a white piece that runs along it. The server only says when a round begins and where the zone is; where the
 * piece is follows from the time since then (the same triangle wave as {@code StirTrack.marker}, but smooth), and the server judges the click.
 */
public final class StirBar {
	/** A round nobody clicks away ends by itself, ticks (the server drops it after 100). */
	private static final double TIMEOUT = 110;

	public record Payload(boolean on, int zone, int track, int zoneLen, int mark, int sweep) implements CustomPacketPayload {
		static final Type<Payload> TYPE = new Type<>(Identifier.fromNamespaceAndPath("minehouse-brewery", "stir"));
		static final StreamCodec<FriendlyByteBuf, Payload> CODEC = CustomPacketPayload.codec(
				(p, buf) -> {
					buf.writeBoolean(p.on());
					buf.writeVarInt(p.zone());
					buf.writeVarInt(p.track());
					buf.writeVarInt(p.zoneLen());
					buf.writeVarInt(p.mark());
					buf.writeVarInt(p.sweep());
				},
				buf -> new Payload(buf.readBoolean(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt()));

		@Override
		public Type<Payload> type() {
			return TYPE;
		}
	}

	private static boolean on;
	private static long begun;
	private static int zone, track = 28, zoneLen = 6, mark = 3, sweep = 24;

	private StirBar() {
	}

	static void init() {
		PayloadTypeRegistry.clientboundPlay().register(Payload.TYPE, Payload.CODEC);
		ClientPlayNetworking.registerGlobalReceiver(Payload.TYPE, (p, ctx) -> ctx.client().execute(() -> {
			on = p.on();
			if (on) {
				begun = System.nanoTime();
				zone = p.zone();
				track = Math.max(2, p.track());
				zoneLen = Math.max(1, p.zoneLen());
				mark = Math.max(1, p.mark());
				sweep = Math.max(1, p.sweep());
			}
		}));
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> on = false);
		HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("minehouse-menu", "stir_bar"), StirBar::extract);
	}

	private static void extract(GuiGraphicsExtractor g, DeltaTracker delta) {
		if (!on) {
			return;
		}
		double elapsed = (System.nanoTime() - begun) / 5e7;
		if (elapsed > TIMEOUT) {
			on = false;
			return;
		}
		int width = Math.min(260, g.guiWidth() - 60);
		int left = (g.guiWidth() - width) / 2;
		int mid = g.guiHeight() / 2 - 10;
		double cell = width / (double) track;

		// the line: a dark edge, then the blue line itself
		g.fill(left - 1, mid - 3, left + width + 1, mid + 3, 0xCC000000);
		g.fill(left, mid - 2, left + width, mid + 2, 0xFF2B5C8F);
		// the green zone, a little taller than the line
		int zl = left + (int) Math.round(zone * cell);
		int zr = left + (int) Math.round((zone + zoneLen) * cell);
		g.fill(zl - 1, mid - 5, zr + 1, mid + 5, 0xCC000000);
		g.fill(zl, mid - 4, zr, mid + 4, 0xFF3FBF4F);

		// the piece: the same wave as the server's, drawn smoothly
		int period = sweep * 2;
		double phase = elapsed % period;
		double pos = phase < sweep ? phase / sweep : (period - phase) / sweep;
		int px = left + (int) Math.round(pos * (track - mark) * cell);
		int pw = Math.max(3, (int) Math.round(mark * cell));
		g.fill(px - 1, mid - 7, px + pw + 1, mid + 7, 0xCC000000);
		g.fill(px, mid - 6, px + pw, mid + 6, 0xFFFFFFFF);

		// a mark at each end, a small triangle over the line
		for (int row = 0; row < 7; row++) {
			int w = 7 - row;
			g.fill(left - 12, mid - 3 - row, left - 12 + w, mid - 2 - row, 0xFF58C9C4);
			g.fill(left + width + 12 - w, mid - 3 - row, left + width + 12, mid - 2 - row, 0xFF58C9C4);
		}
	}
}
