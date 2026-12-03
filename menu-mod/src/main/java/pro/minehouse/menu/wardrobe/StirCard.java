package pro.minehouse.menu.wardrobe;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;

import pro.minehouse.menu.Tr;

/**
 * The stirring game of the brewery (brewery-mod {@code StirGame}) for the client mod: a cauldron over a fire, drawn in pixels, with the
 * brew swirling in it. The wooden shovel goes round the pot; a green sector glows on the brew, drifts a little in some rounds, and the click
 * has to come when the shovel is in it. A gold heart of the sector is the bullseye (two stirs at once). Every round has its own speed and its
 * own width of the sector; hits in a row make a streak, which only ever adds a bonus to the drink. A plaque on the belly of the pot counts the stirs.
 * The server says when a round begins and what it is like; where the shovel and the sector are follows from the time since then (the same
 * formulas as {@code StirTrack.shovel} and {@code StirTrack.centre}, but smooth), and the server judges the click and tells the result.
 */
public final class StirCard {
	private static final int GOLD = 0xFFC857;
	private static final int GREEN = 0x4ADE80;
	private static final int RED = 0xF87171;
	private static final int MUTED = 0xA1A1AA;
	private static final int FAINT = 0x71717A;
	/** A round nobody clicks away ends by itself, ticks (the server drops it after 100). */
	private static final double TIMEOUT = 110;
	/** The pot goes away this many ticks after the last thing the server said. */
	private static final double LINGER = 70;

	private static final int OFF = 0, START = 1, HIT = 2, MISS = 3, PERFECT = 4;
	/** The inner share of the sector that is the bullseye (the server's StirTrack.BULLSEYE). */
	private static final double BULLSEYE = 0.30;

	public record Payload(int state, int centre, int width, int period, int drift, int driftPeriod, int done, int need, int streak, int kind, int colour)
			implements CustomPacketPayload {
		static final Type<Payload> TYPE = new Type<>(Identifier.fromNamespaceAndPath("minehouse-brewery", "stir_game"));
		static final StreamCodec<FriendlyByteBuf, Payload> CODEC = CustomPacketPayload.codec(
				(p, buf) -> {
					buf.writeVarInt(p.state());
					buf.writeVarInt(p.centre());
					buf.writeVarInt(p.width());
					buf.writeVarInt(p.period());
					buf.writeVarInt(p.drift());
					buf.writeVarInt(p.driftPeriod());
					buf.writeVarInt(p.done());
					buf.writeVarInt(p.need());
					buf.writeVarInt(p.streak());
					buf.writeVarInt(p.kind());
					buf.writeVarInt(p.colour());
				},
				buf -> new Payload(buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(),
						buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt()));

		@Override
		public Type<Payload> type() {
			return TYPE;
		}
	}

	private static boolean shown;
	private static long shownAt;
	private static long lastSaid;
	/** A round is running: the shovel moves. */
	private static boolean running;
	private static long begun;
	/** The round, in turns and ticks: the middle of the sector, its width, the ticks of a full turn, how far and how slowly the sector drifts. */
	private static double centre, width = 0.16, drift;
	private static int period = 40, driftPeriod = 50;
	private static int streak;
	/** 0: a cauldron over a fire; 1: the cold cauldron of the mash apparatus. And the colour of the liquid (0 = the usual brew). */
	private static int kind, liquid;
	private static int done, need = 1;
	/** What the last click did (HIT or MISS) and when. */
	private static int result;
	private static long resultAt;
	/** The progress, smoothed. */
	private static double fill;
	/** Where the shovel stopped and where the sector was (in turns), so they stay put between rounds. */
	private static double lastShovel = 0.3, lastCentre = 0.5;

	private StirCard() {
	}

	static void init() {
		PayloadTypeRegistry.clientboundPlay().register(Payload.TYPE, Payload.CODEC);
		ClientPlayNetworking.registerGlobalReceiver(Payload.TYPE, (p, ctx) -> ctx.client().execute(() -> receive(p)));
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
			shown = false;
			running = false;
		});
		HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("minehouse-menu", "stir_card"), StirCard::extract);
	}

	private static void receive(Payload p) {
		long now = System.nanoTime();
		if (p.state() == OFF) {
			running = false;
			lastSaid = Math.min(lastSaid, now - (long) ((LINGER - 15) * 5e7));
			return;
		}
		if (!shown) {
			shown = true;
			shownAt = now;
			fill = Math.max(0, p.done());
			result = 0;
		}
		lastSaid = now;
		done = Math.max(0, p.done());
		need = Math.max(1, p.need());
		streak = Math.max(0, p.streak());
		kind = p.kind();
		liquid = p.colour() & 0xFFFFFF;
		if (p.state() == START) {
			begun = now;
			centre = p.centre() / 1000.0;
			width = Math.max(0.05, p.width() / 1000.0);
			period = Math.max(10, p.period());
			drift = p.drift() / 1000.0;
			driftPeriod = Math.max(10, p.driftPeriod());
			running = true;
			result = 0;
		} else {
			running = false;
			result = p.state();
			resultAt = now;
		}
	}

	// ---- little drawing tools: everything is made of filled rectangles ----------------------------------------------------

	private static int argb(int rgb, double alpha) {
		int al = (int) Mth.clamp(Math.round(alpha * 255), 0, 255);
		return (al << 24) | (rgb & 0xFFFFFF);
	}

	private static int mix(int from, int to, double t) {
		t = Mth.clamp(t, 0, 1);
		int r = (int) Math.round(Mth.lerp(t, (from >> 16) & 0xFF, (to >> 16) & 0xFF));
		int g = (int) Math.round(Mth.lerp(t, (from >> 8) & 0xFF, (to >> 8) & 0xFF));
		int b = (int) Math.round(Mth.lerp(t, from & 0xFF, to & 0xFF));
		return (r << 16) | (g << 8) | b;
	}

	private static void rect(GuiGraphicsExtractor g, int x0, int y0, int x1, int y1, int rgb, double alpha) {
		if (x1 > x0 && y1 > y0 && alpha > 0.004) {
			g.fill(x0, y0, x1, y1, argb(rgb, alpha));
		}
	}

	private static void ell(GuiGraphicsExtractor g, int cx, int cy, int rx, int ry, int rgb, double alpha) {
		ry = Math.max(1, ry);
		for (int dy = -ry; dy <= ry; dy++) {
			double u = dy / (double) ry;
			int h = (int) (rx * Math.sqrt(Math.max(0, 1 - u * u)) + 0.5);
			rect(g, cx - h, cy + dy, cx + h + 1, cy + dy + 1, rgb, alpha);
		}
	}

	private static void line(GuiGraphicsExtractor g, double x0, double y0, double x1, double y1, int rgb, double alpha, int thick) {
		int n = (int) Math.max(Math.abs(x1 - x0), Math.abs(y1 - y0)) + 1;
		for (int i = 0; i <= n; i++) {
			int x = (int) Math.round(x0 + (x1 - x0) * i / n);
			int y = (int) Math.round(y0 + (y1 - y0) * i / n);
			rect(g, x, y, x + thick, y + thick, rgb, alpha);
		}
	}

	/** Where the shovel is, in turns 0..1 (the server's StirTrack.shovel). */
	private static double shovelAt(double ticks) {
		double t = Math.max(0, ticks) / period;
		return t - Math.floor(t);
	}

	/** Where the middle of the sector is, in turns 0..1 (the server's StirTrack.centre). */
	private static double centreAt(double ticks) {
		double c = centre + drift * Math.sin(2 * Math.PI * Math.max(0, ticks) / driftPeriod);
		return c - Math.floor(c);
	}

	/** A point on the surface of the brew: an angle in turns and how far from the middle (0..1). */
	private static int[] onBrew(int cx, int cy, int sx, int sy, double turns, double u) {
		double a = turns * 2 * Math.PI;
		return new int[] {cx + (int) Math.round(Math.cos(a) * u * sx), cy + (int) Math.round(Math.sin(a) * u * sy)};
	}

	private static void extract(GuiGraphicsExtractor g, DeltaTracker delta) {
		if (!shown) {
			return;
		}
		long nowNs = System.nanoTime();
		double sinceSaid = (nowNs - lastSaid) / 5e7;
		double sinceShown = (nowNs - shownAt) / 5e7;
		double el = (nowNs - begun) / 5e7;
		double tick = (nowNs - shownAt) / 5e7 + 100;
		if (running && el > TIMEOUT) {
			running = false;
		}
		if (sinceSaid > LINGER + 8) {
			shown = false;
			return;
		}
		double in = Mth.clamp(sinceShown / 5.0, 0, 1);
		double out = Mth.clamp((LINGER + 8 - sinceSaid) / 8.0, 0, 1);
		double k = (1 - Math.pow(1 - in, 3)) * out;
		Font font = Minecraft.getInstance().font;

		double since = (nowNs - resultAt) / 5e7;
		boolean perfect = result == PERFECT && since < 26;
		boolean hit = (result == HIT && since < 20) || perfect;
		boolean miss = result == MISS && since < 24;
		boolean fin = done >= need;
		fill += (done - fill) * 0.16;
		if (Math.abs(done - fill) < 0.01) {
			fill = done;
		}
		double frac = Mth.clamp(fill / need, 0, 1);

		int cx = g.guiWidth() / 2;
		int cy = g.guiHeight() / 2 + 14 + (int) Math.round((1 - k) * 12);
		if (miss) {
			cx += (int) Math.round(Math.sin(since * 2.6) * 3 * Math.max(0, 1 - since / 16));
		}
		final int rx = 56;
		final int ry = 16;
		int sx0 = cx - (rx - 9);
		int sw = 2 * (rx - 9);

		// the shadow on the ground
		ell(g, cx, cy + 62, 70, 10, 0x000000, 0.28 * k);

		// ---- what the pot stands on: a fire, or a stone stand for the cold mash cauldron ----
		int base = cy + 60;
		boolean cold = kind == 1;
		if (cold) {
			// the mash apparatus: the cold cauldron stands on a stone stand, no fire
			rect(g, cx - 40, base - 8, cx + 40, base + 3, 0x0E0E12, k);
			rect(g, cx - 39, base - 7, cx + 39, base + 2, 0x6E6E78, k);
			rect(g, cx - 39, base - 7, cx + 39, base - 5, 0x8E8E9A, k);
			rect(g, cx - 39, base, cx + 39, base + 2, 0x4A4A54, k);
			for (int i = -3; i <= 3; i++) {
				rect(g, cx + i * 12, base - 7, cx + i * 12 + 1, base + 2, 0x50505A, 0.8 * k);
			}
			rect(g, cx - 30, base - 12, cx - 22, base - 8, 0x5A5A64, k);
			rect(g, cx + 22, base - 12, cx + 30, base - 8, 0x5A5A64, k);
		} else {
		rect(g, cx - 34, base - 2, cx + 34, base + 3, 0x341F14, k);
			rect(g, cx - 30, base - 4, cx + 30, base - 1, 0x4E341E, k);
			for (int i = 0; i < 7; i++) {
				int off = -30 + i * 10;
				int h = 10 + (int) (7 * Math.sin(tick * 0.4 + i * 1.7)) + (int) (4 * frac);
				for (int r = 0; r < h; r++) {
					int hw = Math.max(0, (int) (4.5 * (1 - r / (double) h) + 0.5));
					rect(g, cx + off - hw, base - 6 - r, cx + off + hw + 1, base - 5 - r, r < h * 0.65 ? 0xFF781E : 0xFFCD50, 0.85 * k);
				}
				for (int r = 0; r < h / 2; r++) {
					int hw = Math.max(0, (int) (2 * (1 - r / (h / 2.0)) + 0.5));
					rect(g, cx + off - hw, base - 6 - r, cx + off + hw + 1, base - 5 - r, 0xFFEB96, 0.8 * k);
				}
			}
		}

		// ---- the iron pot: lit from the left, glowing red near the fire ----
		final int bodyH = 46;
		double hot = kind == 1 ? 0 : Math.min(1, 0.35 + 0.5 * frac);
		double[] shades = {0.62, 0.5, 0.36, 0.24, 0.16, 0.10};
		for (int r = 0; r <= bodyH; r++) {
			int hw = (int) (rx * Math.sqrt(Math.max(0, 1 - Math.pow(r / (double) bodyH, 2))) + 0.5);
			if (hw <= 0) {
				continue;
			}
			int y = cy + r;
			int l = cx - hw;
			int width = 2 * hw;
			for (int seg = 0; seg < 6; seg++) {
				int a = l + width * seg / 6;
				int b = l + width * (seg + 1) / 6;
				int col = mix(0x1E1E24, 0x787A86, shades[seg]);
				double glow = Math.max(0, (r - bodyH * 0.55) / (bodyH * 0.45)) * hot * 0.55;
				col = mix(col, 0xC84618, glow);
				rect(g, a, y, b, y + 1, col, k);
			}
			rect(g, l, y, l + 1, y + 1, 0x0A0A0E, k);
			rect(g, cx + hw - 1, y, cx + hw, y + 1, 0x0A0A0E, k);
		}
		for (int rr = 14; rr <= 15; rr++) {
			int hw = (int) (rx * Math.sqrt(1 - Math.pow(rr / (double) bodyH, 2)) + 0.5);
			rect(g, cx - hw + 2, cy + rr, cx + hw - 2, cy + rr + 1, 0x121216, 0.7 * k);
		}
		for (int i = -4; i <= 4; i++) {
			int hw = (int) (rx * Math.sqrt(1 - Math.pow(10 / (double) bodyH, 2)));
			if (Math.abs(i * 11) < hw - 4) {
				rect(g, cx + i * 11, cy + 9, cx + i * 11 + 2, cy + 11, 0x9698A4, 0.8 * k);
			}
		}
		for (int sgn = -1; sgn <= 1; sgn += 2) {
			ell(g, cx + sgn * (rx + 1), cy + 10, 5, 5, 0x141418, k);
		}

		// ---- the rim and the surface of the brew ----
		ell(g, cx, cy, rx + 2, ry + 2, 0x0E0E12, k);
		ell(g, cx, cy, rx, ry, 0x60626E, k);
		ell(g, cx, cy - 1, rx - 2, ry - 2, 0x3C3E48, k);
		int brew = liquid != 0 ? mix(liquid, 0xFFFFFF, 0.12) : fin ? 0xD29628 : 0xB06824;
		if (miss) {
			brew = mix(brew, 0x463228, 0.5 * Math.max(0, 1 - since / 24));
		}
		final int sx = rx - 6;
		final int sy = ry - 4;
		ell(g, cx, cy, sx, sy, mix(liquid != 0 ? mix(liquid, 0x000000, 0.45) : 0x3C2410, brew, 0.55 + 0.45 * frac), k);
		// the swirl turns faster the more it is stirred
		double sp = 0.18 * (1 + 1.8 * frac);
		for (int arm = 0; arm < 3; arm++) {
			for (int j = 0; j < 26; j++) {
				double u = j / 25.0;
				double a = arm * 2.09 + tick * sp + u * 4.2;
				int px = cx + (int) (Math.cos(a) * u * (sx - 3));
				int py = cy + (int) (Math.sin(a) * u * (sy - 2));
				rect(g, px, py, px + 2, py + 1, 0xFFD696, 0.28 * k * (1 - u * 0.4));
			}
		}
		for (int j = 0; j < 7; j++) {
			double ph = (tick * 0.05 * (1 + frac) + j * 0.37) % 1.0;
			int bx = cx + (int) (Math.sin(j * 2.7) * (sx - 8));
			int by = cy + (int) (Math.cos(j * 1.9) * (sy - 3));
			int r = 1 + (int) (ph * 2.4);
			if (ph < 0.85) {
				ell(g, bx, by, r, Math.max(1, r / 2), 0xFFE2AA, 0.55 * k * (1 - ph));
			}
		}

		// ---- the target: a green sector of the brew, with a gold heart; the click has to come when the shovel is in it ----
		boolean over = false;
		boolean bullseye = false;
		double shovel = lastShovel;
		double middle = running ? centreAt(el) : lastCentre;
		if (running) {
			shovel = shovelAt(el);
			lastShovel = shovel;
			lastCentre = middle;
			double gap = Math.abs(shovel - middle);
			gap = Math.min(gap, 1 - gap);
			over = gap <= width / 2;
			bullseye = gap <= width / 2 * BULLSEYE;
		}
		double breath = 0.5 + 0.5 * Math.sin(tick * 0.3);
		double glow = hit ? 1 - since / 20 : over ? 1 : 0;
		int gcol = mix(0x32AA62, GREEN, 0.4 + 0.3 * breath + 0.3 * glow);
		if (miss) {
			gcol = mix(gcol, 0x5A5A60, 0.7);
		}
		final int ox = sx - 3;
		final int oy = sy - 2;
		double half = width / 2;
		for (double d = -half; d <= half; d += 0.006) {
			boolean edge = Math.abs(d) > half - 0.012;
			boolean heart = Math.abs(d) <= half * BULLSEYE;
			for (double u = 0.3; u <= 0.98; u += 0.07) {
				int[] pt = onBrew(cx, cy, ox, oy, middle + d, u);
				int col = heart ? mix(gcol, GOLD, 0.55 + 0.3 * breath + 0.15 * (bullseye ? 1 : 0)) : gcol;
				rect(g, pt[0], pt[1], pt[0] + 2, pt[1] + 2, col, (heart ? 0.55 : 0.34 + 0.2 * glow) * k);
			}
			if (edge) {
				for (double u = 0.3; u <= 1.0; u += 0.035) {
					int[] pt = onBrew(cx, cy, ox, oy, middle + d, u);
					rect(g, pt[0], pt[1], pt[0] + 2, pt[1] + 2, GREEN, 0.85 * k);
				}
			}
		}
		for (int j = 0; j < 5; j++) {
			double rr = (tick * 0.12 + j * 1.26) % 1.0;
			int[] pt = onBrew(cx, cy, ox, oy, middle + (((j * 0.37) % 1) - 0.5) * width * 0.8, 0.45 + (j % 3) * 0.2);
			ell(g, pt[0], pt[1], 1 + (int) (rr * 3), Math.max(1, (int) (rr * 1.5)), 0xDCFFE6, 0.5 * k * (1 - rr));
		}

		// ---- the shovel goes round the pot; the handle is held from above ----
		if (running) {
			for (int i = 8; i >= 1; i--) {
				int[] tr = onBrew(cx, cy, ox, oy, shovelAt(el - i * 0.9), 0.78);
				ell(g, tr[0], tr[1], 3 + i / 3, 1 + i / 5, 0xFFE6BE, 0.16 * k * (9 - i) / 8.0);
			}
		}
		int[] tip = onBrew(cx, cy, ox, oy, shovel, 0.78);
		int tx = tip[0];
		int ty = tip[1] + (int) (1.5 * Math.sin(tick * 0.5));
		int hx = cx + 14;
		int hy = cy - 56;
		line(g, hx, hy, tx, ty - 1, 0x000000, 0.5 * k, 4);
		line(g, hx, hy, tx, ty - 1, 0x7A5428, k, 3);
		line(g, hx, hy, tx, ty - 1, 0xB08042, 0.9 * k, 1);
		line(g, hx - 1, hy - 1, hx + 3, hy - 8, 0x000000, 0.5 * k, 5);
		line(g, hx, hy, hx + 3, hy - 7, 0x604220, k, 3);
		int blade = over || hit ? GOLD : 0xD6AC64;
		ell(g, tx, ty + 1, 6, 4, 0x000000, 0.55 * k);
		ell(g, tx, ty, 5, 3, blade, k);
		ell(g, tx, ty, 5, 3, 0xB06824, 0.35 * k);
		ell(g, tx - 1, ty - 1, 2, 1, 0xFFFFFF, 0.35 * k);
		if (over) {
			ell(g, tx, ty, bullseye ? 12 : 9, bullseye ? 7 : 5, bullseye ? 0xFFFFFF : GOLD, bullseye ? 0.3 * k : 0.22 * k);
		}
		// the front lip of the rim over the brew
		for (int dx = -rx - 2; dx <= rx + 2; dx++) {
			double u = dx / (double) (rx + 2);
			int yy = (int) ((ry + 2) * Math.sqrt(Math.max(0, 1 - u * u)));
			rect(g, cx + dx, cy + yy - 1, cx + dx + 1, cy + yy + 1, 0x787A86, k);
		}

		// a hit: a ring of drops and a splash
		if (hit) {
			for (int j = 0; j < 14; j++) {
				double ang = j / 14.0 * 2 * Math.PI;
				double r = 3 + since * 2.2;
				int px = tx + (int) (Math.cos(ang) * r);
				int py = ty + (int) (Math.sin(ang) * r * 0.4);
				rect(g, px, py, px + 2, py + 1, j % 2 == 1 ? 0xFFFFFF : GREEN, Math.max(0, 1 - since / 20) * k);
			}
			for (int j = 0; j < 8; j++) {
				double vx = (j - 3.5) * 0.9;
				double vy = -3.4 - (j % 3) * 0.7;
				int px = tx + (int) (vx * since);
				int py = ty + (int) (vy * since + 0.22 * since * since);
				rect(g, px, py, px + 2, py + 2, 0xFFD696, Math.max(0, 1 - since / 16) * k);
			}
		}

		// steam: more of it the better the brew is
		for (int j = 0; j < (kind == 1 ? 0 : 6); j++) {
			double ph = (tick * 0.02 * (1 + frac) + j * 0.17) % 1.0;
			int spx = cx - 30 + j * 12 + (int) (Math.sin(tick * 0.1 + j * 2) * 4);
			int spy = cy - 8 - (int) (ph * 40);
			ell(g, spx, spy, 2 + (int) (ph * 4), 2 + (int) (ph * 3), 0xEBEBF0, 0.16 * k * (1 - ph) * (0.5 + frac));
		}

		// ---- the plaque on the belly: how many stirs are done ----
		int px0 = cx - 24;
		int py0 = cy + 24;
		rect(g, px0 - 1, py0 - 1, px0 + 49, py0 + 19, 0x000000, 0.6 * k);
		rect(g, px0, py0, px0 + 48, py0 + 18, 0x221C14, k);
		rect(g, px0, py0, px0 + 48, py0 + 1, 0xB0823C, k);
		rect(g, px0, py0 + 17, px0 + 48, py0 + 18, 0x785628, k);
		rect(g, px0, py0, px0 + 1, py0 + 18, 0xB0823C, k);
		rect(g, px0 + 47, py0, px0 + 48, py0 + 18, 0x785628, k);
		int n = Math.min(need, 12);
		int on = (int) Math.round(fill / need * n);
		for (int i = 0; i < n; i++) {
			int x = px0 + 2 + i * (44 / n);
			rect(g, x, py0 + 12, x + Math.max(2, 44 / n - 1), py0 + 15, i < on ? (fin ? GREEN : GOLD) : 0x3C3224, k);
		}
		String count = Math.min(done, need) + "/" + need;
		g.text(font, Component.literal(count), cx - font.width(count) / 2, py0 + 2, argb(fin ? GREEN : GOLD, k), false);

		// ---- the words ----
		String titleText = kind == 1 ? (fin ? Tr.s("Брага размешана!", "The mash is stirred!") : Tr.s("Помешай брагу", "Stir the mash"))
				: fin ? Tr.s("Размешано!", "Stirred!") : Tr.s("Помешай варево", "Stir the brew");
		Component title = Component.literal(titleText).withStyle(st -> st.withBold(true));
		g.text(font, title, cx - font.width(title) / 2, cy - 80, argb(fin ? GREEN : GOLD, k), true);
		// a big batch is harder (the server's StirTrack.difficulty: from 6 stirs a pot up to 24): the card says so
		boolean big = need >= 14;
		if (big && streak < 2 && !fin) {
			String warn = need >= 22 ? Tr.s("Огромная партия: лопата быстрее", "A huge batch: the shovel is quicker") : Tr.s("Большая партия: мешать сложнее", "A big batch: harder to stir");
			g.text(font, Component.literal(warn), cx - font.width(warn) / 2, cy - 68, argb(0xFB923C, k), true);
		}
		if (streak >= 2 && !fin) {
			String st = Tr.s("Серия ×", "Streak ×") + streak + (streak >= 3 ? Tr.s("  бонус к качеству", "  quality bonus") : "");
			g.text(font, Component.literal(st), cx - font.width(st) / 2, cy - 68, argb(streak >= 3 ? GOLD : MUTED, k), true);
		}
		String line;
		int colour;
		if (perfect) {
			line = fin ? Tr.s("В яблочко! Готово, размешано", "Bullseye! Done, it is stirred") : Tr.s("В яблочко! Два помешивания", "Bullseye! Two stirs");
			colour = GOLD;
		} else if (hit) {
			line = fin ? (kind == 1 ? Tr.s("Готово! Брага размешана", "Done! The mash is stirred") : Tr.s("Готово! Варево размешано", "Done! The brew is stirred")) : Tr.s("Отлично!", "Nice!");
			colour = GREEN;
		} else if (miss) {
			line = Tr.s("Мимо! Ещё раз", "Missed! Again");
			colour = RED;
		} else if (running) {
			line = Tr.s("Клик, когда лопата в зелёном", "Click when the shovel is in the green");
			colour = MUTED;
		} else if (fin) {
			line = Tr.s("Можно набирать бутылками", "You can fill bottles now");
			colour = GREEN;
		} else {
			line = Tr.s("Клик лопатой, чтобы начать", "Click with the shovel to start");
			colour = FAINT;
		}
		g.text(font, Component.literal(line), cx - font.width(line) / 2, base + 6, argb(colour, k), true);
	}
}
