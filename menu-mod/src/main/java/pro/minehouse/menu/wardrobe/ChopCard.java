package pro.minehouse.menu.wardrobe;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

import pro.minehouse.menu.Tr;

/**
 * The chopping game of the cooking mod (cooking-mod {@code ChopGame}) for the client mod: a cutting board with the food on it, drawn in
 * pixels in the vanilla manner, golden cut marks over it and an iron sword that runs along the board. A click as the sword passes a mark
 * cuts the food there: the pieces part, chips fly, the mark turns green, yellow, orange or red by how clean the cut was. The server says
 * what the food is and how many pieces it falls into and judges the clicks; where the sword is follows from the time since the round began
 * (the same formula as {@code ChopTrack.knife}), and every cut it makes is told back to the card.
 *
 * <p>All drawing goes through {@link Pen} (filled rectangles and text), so the same code can be drawn to an image for a look.
 */
public final class ChopCard {
	public static final int OFF = 0, START = 1, CUT = 2, END = 3;
	public static final int CLEAN = 0, FAIR = 1, RAGGED = 2, STRAY = 3, MISS = 4;
	/** The foods the card can draw (the server's ChopGame.look). */
	public static final int CARROT = 0, MEAT = 1, FISH = 2, POTATO = 3, BEET = 4, PUMPKIN = 5, MUSHROOM = 6, GREENS = 7, BREAD = 8, APPLE = 9, MELON = 10, GENERIC = 11;

	private static final int GOLD = 0xFFC857;
	private static final int GREEN = 0x4ADE80;
	private static final int RED = 0xF87171;
	private static final int ORANGE = 0xFB923C;
	private static final int YELLOW = 0xFACC15;
	private static final int MUTED = 0xBDB3A4;
	private static final int FAINT = 0x8A8478;
	/** The track of the server's ChopTrack in cells, and how many pixels a cell is on the card. */
	private static final int TRACK = 32;
	private static final double PX = 6.25;
	/** Pixels of the card for one pixel of a vanilla sprite. */
	private static final int SPRITE_S = 6;
	/** The card goes away this many ticks after the last word of the server (the round, then a moment to look at the result). */
	private static final double LINGER = 90;

	public record Payload(int state, int food, int colour, int cuts, int pieces, int lead, int speed, int index, int kind, int grade, int quality, String item)
			implements CustomPacketPayload {
		static final Type<Payload> TYPE = new Type<>(Identifier.fromNamespaceAndPath("minehouse-cooking", "chop"));
		static final StreamCodec<FriendlyByteBuf, Payload> CODEC = CustomPacketPayload.codec(
				(p, buf) -> {
					buf.writeVarInt(p.state());
					buf.writeVarInt(p.food());
					buf.writeVarInt(p.colour());
					buf.writeVarInt(p.cuts());
					buf.writeVarInt(p.pieces());
					buf.writeVarInt(p.lead());
					buf.writeVarInt(p.speed());
					buf.writeVarInt(p.index());
					buf.writeVarInt(p.kind());
					buf.writeVarInt(p.grade());
					buf.writeVarInt(p.quality());
					buf.writeUtf(p.item());
				},
				buf -> new Payload(buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(),
						buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readUtf()));

		@Override
		public Type<Payload> type() {
			return TYPE;
		}
	}

	/** What the card needs to draw one frame; the clock is in game ticks (fractions allowed). */
	public static final class Model {
		public int food = CARROT;
		public int colour;
		public int cuts = 4;
		public int pieces = 4;
		public String title = "";
		/** The item being cut (minecraft:carrot): its sprite is what the card cuts, when the pen can give it. */
		public String item = "";
		public double lead = 12;
		/** Cells the sword runs in a tick. */
		public double speed = 0.6;
		public double begun;
		public boolean running;
		public boolean finished;
		public double finishedAt;
		public int grade = 2;
		public int quality = 100;
		/** Per mark: what the cut was (CLEAN..MISS), or -1 while it waits; and when it was made. */
		public int[] result = new int[0];
		public double[] at = new double[0];
		/** Stray cuts: where the sword was (in cells) and when. */
		public final java.util.List<double[]> strays = new java.util.ArrayList<>();
		/** The last click of any kind (the sword drops on it). */
		public double clickedAt = -100;
		public double clickedCell;

		public void start(int cuts) {
			this.cuts = cuts;
			result = new int[Math.max(0, cuts - 1)];
			at = new double[result.length];
			java.util.Arrays.fill(result, -1);
			strays.clear();
			finished = false;
			clickedAt = -100;
		}
	}

	/** The little the card needs of a screen: filled rectangles (ARGB) and text. */
	public interface Pen {
		void fill(int x0, int y0, int x1, int y1, int argb);

		void text(String s, int x, int y, int argb, boolean bold);

		int width(String s, boolean bold);

		/** The 16x16 ARGB sprite of a texture of the game (the resource packs of the player count), or null: the card then draws its own art. */
		default int[] sprite(String path) {
			return null;
		}
	}

	/** A sprite of 16x16 pixels and the box of the pixels that show. */
	private record Sprite(int[] px, int minX, int maxX, int minY, int maxY, int avg) {
		int w() {
			return maxX - minX + 1;
		}

		int h() {
			return maxY - minY + 1;
		}

		int at(int x, int y) {
			return px[y * 16 + x];
		}

		static Sprite of(int[] px) {
			if (px == null || px.length != 256) {
				return null;
			}
			int minX = 16, maxX = -1, minY = 16, maxY = -1;
			long r = 0, g = 0, b = 0, n = 0;
			for (int y = 0; y < 16; y++) {
				for (int x = 0; x < 16; x++) {
					int c = px[y * 16 + x];
					if ((c >>> 24) > 40) {
						minX = Math.min(minX, x);
						maxX = Math.max(maxX, x);
						minY = Math.min(minY, y);
						maxY = Math.max(maxY, y);
						r += (c >> 16) & 255;
						g += (c >> 8) & 255;
						b += c & 255;
						n++;
					}
				}
			}
			if (n < 6) {
				return null;
			}
			return new Sprite(px, minX, maxX, minY, maxY, (int) (r / n) << 16 | (int) (g / n) << 8 | (int) (b / n));
		}
	}

	/** Reads a texture into 16x16 ARGB (the first frame of an animated one; a bigger texture of a resource pack is sampled down). */
	public static int[] decode(InputStream in) {
		try {
			java.awt.image.BufferedImage img = javax.imageio.ImageIO.read(in);
			if (img == null) {
				return null;
			}
			int w = img.getWidth();
			int[] out = new int[256];
			for (int y = 0; y < 16; y++) {
				for (int x = 0; x < 16; x++) {
					out[y * 16 + x] = img.getRGB(Math.min(w - 1, x * w / 16 + w / 32), Math.min(img.getHeight() - 1, y * w / 16 + w / 32));
				}
			}
			return out;
		} catch (java.io.IOException | RuntimeException e) {
			return null;
		}
	}

	private static final Map<String, int[]> SPRITES = new HashMap<>();
	private static final int[] NONE = new int[0];

	/** The texture of the game under {@code path} (textures/item/carrot.png), cached; null when there is none. */
	private static int[] load(String path) {
		int[] have = SPRITES.get(path);
		if (have == null) {
			try {
				var res = Minecraft.getInstance().getResourceManager().getResource(Identifier.withDefaultNamespace(path));
				if (res.isPresent()) {
					try (InputStream in = res.get().open()) {
						have = decode(in);
					}
				}
			} catch (java.io.IOException | RuntimeException e) {
				have = null;
			}
			SPRITES.put(path, have == null ? NONE : have);
		}
		return have == null || have.length == 0 ? null : have;
	}

	// ---- the connection --------------------------------------------------------------------------------------

	private static final Model M = new Model();
	private static boolean shown;
	private static long shownAt;
	private static long lastSaid;

	private ChopCard() {
	}

	static void init() {
		PayloadTypeRegistry.clientboundPlay().register(Payload.TYPE, Payload.CODEC);
		ClientPlayNetworking.registerGlobalReceiver(Payload.TYPE, (p, ctx) -> ctx.client().execute(() -> receive(p)));
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> shown = false);
		HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("minehouse-menu", "chop_card"), ChopCard::extract);
	}

	private static double now() {
		return System.nanoTime() / 5e7;
	}

	private static void receive(Payload p) {
		double t = now();
		if (p.state() == OFF) {
			if (shown) {
				lastSaid = Math.min(lastSaid, System.nanoTime() - (long) ((LINGER - 6) * 5e7));
			}
			M.running = false;
			return;
		}
		if (!shown) {
			shown = true;
			shownAt = System.nanoTime();
		}
		lastSaid = System.nanoTime();
		switch (p.state()) {
			case START -> {
				M.food = p.food();
				M.colour = p.colour() & 0xFFFFFF;
				M.pieces = p.pieces();
				M.lead = p.lead();
				M.speed = p.speed() / 1000.0;
				M.start(p.cuts());
				M.title = title(p.item());
				M.item = p.item();
				M.begun = t;
				M.running = true;
			}
			case CUT -> {
				if (p.index() >= 0 && p.index() < M.result.length) {
					M.result[p.index()] = p.kind();
					M.at[p.index()] = t;
				} else if (p.kind() == STRAY) {
					M.strays.add(new double[] {knifeCell(t - M.begun), t});
				}
				if (p.kind() != MISS) {
					M.clickedAt = t;
					M.clickedCell = knifeCell(t - M.begun);
				}
			}
			case END -> {
				M.running = false;
				M.finished = true;
				M.finishedAt = t;
				M.grade = p.grade();
				M.quality = p.quality();
				for (int i = 0; i < M.result.length; i++) {
					if (M.result[i] < 0) {
						M.result[i] = MISS;
						M.at[i] = t;
					}
				}
			}
			default -> {
			}
		}
	}

	private static String title(String item) {
		Identifier id = Identifier.tryParse(item);
		if (id == null) {
			return "";
		}
		return BuiltInRegistries.ITEM.getOptional(id).map(i -> new ItemStack(i).getHoverName().getString()).orElse("");
	}

	private static double knifeCell(double elapsed) {
		return Math.max(0, Math.min(TRACK, (elapsed - M.lead) * M.speed));
	}

	private static void extract(GuiGraphicsExtractor g, DeltaTracker delta) {
		if (!shown) {
			return;
		}
		double sinceSaid = (System.nanoTime() - lastSaid) / 5e7;
		if (sinceSaid > LINGER) {
			shown = false;
			return;
		}
		double in = Math.max(0, Math.min(1, (System.nanoTime() - shownAt) / 5e7 / 5.0));
		double out = Math.max(0, Math.min(1, (LINGER - sinceSaid) / 8.0));
		double k = (1 - Math.pow(1 - in, 3)) * out;
		Font font = Minecraft.getInstance().font;
		Pen pen = new Pen() {
			@Override
			public void fill(int x0, int y0, int x1, int y1, int argb) {
				g.fill(x0, y0, x1, y1, argb);
			}

			@Override
			public void text(String s, int x, int y, int argb, boolean bold) {
				Component c = Component.literal(s);
				g.text(font, bold ? c.copy().withStyle(st -> st.withBold(true)) : c, x, y, argb, true);
			}

			@Override
			public int width(String s, boolean bold) {
				Component c = Component.literal(s);
				return font.width(bold ? c.copy().withStyle(st -> st.withBold(true)) : c);
			}

			@Override
			public int[] sprite(String path) {
				return load(path);
			}
		};
		paint(pen, g.guiWidth() / 2, g.guiHeight() / 2 + 6, k, now(), M);
	}

	// ---- drawing ---------------------------------------------------------------------------------------------

	private static int argb(int rgb, double alpha) {
		int al = (int) Math.max(0, Math.min(255, Math.round(alpha * 255)));
		return (al << 24) | (rgb & 0xFFFFFF);
	}

	private static int mix(int from, int to, double t) {
		t = Math.max(0, Math.min(1, t));
		int r = (int) Math.round(((from >> 16) & 255) * (1 - t) + ((to >> 16) & 255) * t);
		int gr = (int) Math.round(((from >> 8) & 255) * (1 - t) + ((to >> 8) & 255) * t);
		int b = (int) Math.round((from & 255) * (1 - t) + (to & 255) * t);
		return (r << 16) | (gr << 8) | b;
	}

	private static int hash(int x, int y, int salt) {
		int h = x * 374761393 + y * 668265263 + salt * 1274126177;
		h = (h ^ (h >>> 13)) * 1274126177;
		return (h ^ (h >>> 16)) & 0x7FFFFFFF;
	}

	private static void rect(Pen p, double x0, double y0, double x1, double y1, int rgb, double a) {
		int ix0 = (int) Math.round(x0), iy0 = (int) Math.round(y0), ix1 = (int) Math.round(x1), iy1 = (int) Math.round(y1);
		if (ix1 > ix0 && iy1 > iy0 && a > 0.004) {
			p.fill(ix0, iy0, ix1, iy1, argb(rgb, a));
		}
	}

	private static void ell(Pen p, double cx, double cy, double rx, double ry, int rgb, double a) {
		int r = (int) Math.max(1, Math.round(ry));
		for (int dy = -r; dy <= r; dy++) {
			double u = dy / (double) r;
			double h = rx * Math.sqrt(Math.max(0, 1 - u * u));
			rect(p, cx - h, cy + dy, cx + h + 1, cy + dy + 1, rgb, a);
		}
	}

	private static void line(Pen p, double x0, double y0, double x1, double y1, int rgb, double a, int thick) {
		int n = (int) Math.max(Math.abs(x1 - x0), Math.abs(y1 - y0)) + 1;
		for (int i = 0; i <= n; i++) {
			double x = x0 + (x1 - x0) * i / n;
			double y = y0 + (y1 - y0) * i / n;
			rect(p, x, y, x + thick, y + thick, rgb, a);
		}
	}

	private static double ease(double t) {
		t = Math.max(0, Math.min(1, t));
		return 1 - Math.pow(1 - t, 3);
	}

	private static int markColour(int kind) {
		return switch (kind) {
			case CLEAN -> GREEN;
			case FAIR -> YELLOW;
			case RAGGED -> ORANGE;
			case STRAY -> RED;
			default -> 0x9CA3AF;
		};
	}

	private static String markWord(int kind) {
		return switch (kind) {
			case CLEAN -> Tr.s("Чисто!", "Clean!");
			case FAIR -> Tr.s("Неплохо", "Fair");
			case RAGGED -> Tr.s("Криво", "Ragged");
			case STRAY -> Tr.s("Мимо!", "Off!");
			default -> Tr.s("Пропуск", "Missed");
		};
	}

	/** The marks as the server's ChopTrack.markAt places them. */
	private static double markCell(int i, int cuts) {
		return (i + 1) * (double) TRACK / cuts;
	}

	/** The widths of the clean, fair and ragged zones around a mark, in cells (the server's ChopTrack.tolerance). */
	private static double[] zones(int cuts) {
		double spacing = (double) TRACK / cuts;
		return new double[] {Math.min(1.2, 0.2 * spacing), Math.min(2.2, 0.35 * spacing), Math.min(3.2, 0.45 * spacing)};
	}

	/** Draws one frame of the card, centred on (cx, cy); {@code k} is how much of it shows (0..1, fades in and out). */
	public static void paint(Pen p, int cx, int cy, double k, double t, Model m) {
		double el = t - m.begun;
		int marks = m.result.length;
		double knife = m.running || m.finished ? Math.max(0, Math.min(TRACK, (el - m.lead) * m.speed)) : 0;
		if (m.finished) {
			knife = TRACK;
		}
		final Sprite fs = foodSprite(p, m);
		final Sprite blade = fs == null ? null : swordSprite(p);
		final double pxw = fs != null ? fs.w() * SPRITE_S / (double) TRACK : PX;
		final int x0 = fs != null ? cx - fs.w() * SPRITE_S / 2 : cx - 100;
		final int footY = cy + 34;
		final int foodH = fs != null ? fs.h() * SPRITE_S : 42;
		final int top = footY - foodH;
		// where the golden guides begin and the pennants sit: close over the food when it is a tall sprite
		final int guideTop = fs != null ? top - 6 : top - 44;
		final int headY = fs != null ? cy + 49 : cy - 110;
		final int subY = fs != null ? cy + 60 : cy - 98;
		final int plaqueY = fs != null ? cy + 72 : cy + 56;
		double fin = m.finished ? t - m.finishedAt : 0;

		// ---- the board, as the table of the stove has it: an oak board with a rope hole, a shadow on the stove ----
		rect(p, cx - 116, cy + 44, cx + 116, cy + 52, 0x000000, 0.22 * k);
		rect(p, cx - 113, cy + 26, cx + 113, cy + 46, 0x1B1209, k);
		for (int y = cy + 27; y < cy + 40; y++) {
			int band = (y - cy) / 4;
			int base = band % 2 == 0 ? 0xB8945F : 0xAB8754;
			rect(p, cx - 112, y, cx + 112, y + 1, base, k);
		}
		for (int i = 0; i < 22; i++) {
			int gx = cx - 108 + hash(i, 1, 7) % 214;
			int gy = cy + 27 + hash(i, 2, 7) % 13;
			rect(p, gx, gy, gx + 6 + hash(i, 3, 7) % 14, gy + 1, 0x8F6B3A, 0.55 * k);
		}
		rect(p, cx - 112, cy + 27, cx + 112, cy + 28, 0xD1AC74, k);
		rect(p, cx - 112, cy + 40, cx + 112, cy + 46, 0x8A6A3A, k);
		rect(p, cx - 112, cy + 40, cx + 112, cy + 41, 0x6E5129, k);
		rect(p, cx - 112, cy + 45, cx + 112, cy + 46, 0x4E3818, k);
		ell(p, cx + 100, cy + 33, 4, 2, 0x4E3818, k);
		ell(p, cx + 100, cy + 32, 3, 1, 0x1B1209, k);

		// ---- the food: pieces, parted at every cut ----
		double[] shift = new double[marks + 1];
		double[] lift = new double[marks + 1];
		double total = 0;
		for (int i = 0; i < marks; i++) {
			double gap = 0;
			if (m.result[i] >= 0 && m.result[i] != MISS) {
				double grown = ease((t - m.at[i]) / 6.0);
				gap = (m.result[i] == CLEAN ? 3.5 : m.result[i] == FAIR ? 3 : 5) * grown * (m.item.isEmpty() ? 1 : 1.6);
				lift[i + 1] = lift[i] + (m.result[i] == RAGGED ? ((hash(i, 5, 9) % 2 == 0 ? 1 : -1) * 2.0 * grown) : 0);
			} else {
				lift[i + 1] = lift[i];
			}
			shift[i + 1] = shift[i] + gap;
			total += gap;
		}
		ell(p, cx, footY + 1, (fs != null ? fs.w() * SPRITE_S / 2.0 : 98) + total / 2, 3, 0x000000, 0.28 * k);
		for (int piece = 0; piece <= marks; piece++) {
			double a = piece == 0 ? 0 : markCell(piece - 1, m.cuts);
			double b = piece == marks ? TRACK : markCell(piece, m.cuts);
			double dx = shift[piece] - total / 2;
			int xa = (int) Math.round(a * pxw);
			int xb = (int) Math.round(b * pxw);
			int liftY = (int) Math.round(lift[piece]);
			boolean cutLeft = piece > 0 && m.result[piece - 1] >= 0 && m.result[piece - 1] != MISS;
			boolean cutRight = piece < marks && m.result[piece] >= 0 && m.result[piece] != MISS;
			if (fs != null) {
				drawSpritePiece(p, fs, x0 + (int) Math.round(dx), xa, xb, cutLeft, cutRight, footY, liftY, k);
				continue;
			}
			for (int x = xa; x < xb; x++) {
				drawColumn(p, m, x0 + x + (int) Math.round(dx), x, xa, xb, cutLeft, cutRight, top, footY, liftY, k);
			}
			if (piece == 0) {
				decorLeft(p, m, x0 + (int) Math.round(dx), top, footY, liftY, k);
			}
		}

		// ---- the marks: a golden guide to cut by, with the zone of a clean cut glowing on the food ----
		double[] zone = zones(m.cuts);
		double pulse = 0.5 + 0.5 * Math.sin(t * 0.3);
		for (int i = 0; i < marks; i++) {
			int res = m.result[i];
			double mx = x0 + markCell(i, m.cuts) * pxw;
			if (res < 0) {
				rect(p, mx - zone[1] * pxw, top - 4, mx + zone[1] * pxw, footY, GOLD, (0.07 + 0.04 * pulse) * k);
				rect(p, mx - zone[0] * pxw, top - 4, mx + zone[0] * pxw, footY, GOLD, (0.10 + 0.06 * pulse) * k);
				for (int y = guideTop; y < footY; y += 4) {
					rect(p, mx, y, mx + 1, y + 2, GOLD, (0.55 + 0.25 * pulse) * k);
				}
			}
			int col = res < 0 ? GOLD : markColour(res);
			double since = res < 0 ? 99 : t - m.at[i];
			double bob = res < 0 ? 0 : -Math.min(since, 8) * 0.0;
			// a pennant at the top of the guide
			for (int r = 0; r < 4; r++) {
				rect(p, mx - 4 + r, guideTop - 8 + r + bob, mx + 5 - r, guideTop - 7 + r + bob, 0x000000, 0.7 * k);
				rect(p, mx - 3 + r, guideTop - 8 + r + bob, mx + 4 - r, guideTop - 7 + r + bob, col, k);
			}
			if (res >= 0 && since < 26) {
				String w = markWord(res);
				int tw = p.width(w, true);
				double rise = ease(since / 10.0) * 7;
				p.text(w, (int) Math.round(mx - tw / 2.0), (int) Math.round(guideTop - (fs != null ? 64 : 18) - rise - (i % 2) * 8), argb(col, Math.max(0, Math.min(1, (26 - since) / 10.0)) * k), true);
			}
		}
		for (double[] s : m.strays) {
			double since = t - s[1];
			if (since < 18) {
				double mx = x0 + s[0] * pxw;
				line(p, mx - 4, top - 6, mx + 4, footY, RED, Math.max(0, 1 - since / 18) * 0.8 * k, 1);
			}
		}

		// ---- chips of food fly from every cut ----
		for (int i = 0; i < marks; i++) {
			double since = t - m.at[i];
			if (m.result[i] >= 0 && m.result[i] != MISS && since >= 0 && since < 14) {
				double mx = x0 + markCell(i, m.cuts) * pxw;
				for (int j = 0; j < 9; j++) {
					double vx = ((hash(i, j, 11) % 100) / 100.0 - 0.5) * 3.2;
					double vy = -2.2 - (hash(i, j, 12) % 100) / 100.0 * 2.4;
					double px = mx + vx * since;
					double py = footY - 12 + vy * since + 0.32 * since * since;
					int chip = fs != null ? fs.avg() : foodColour(m);
						int col = j % 3 == 0 ? mix(chip, 0xFFFFFF, 0.35) : chip;
					rect(p, px, py, px + 2, py + 2, col, Math.max(0, 1 - since / 14) * k);
				}
			}
		}

		// ---- the iron sword: tip down, runs along the board, drops on a click ----
		double since = t - m.clickedAt;
		double drop = since >= 0 && since < 7 ? (fs != null ? 28 : 20) * Math.sin(Math.PI * since / 7) : 0;
		double sx = x0 + knife * pxw;
		double wait = m.running && el < m.lead ? Math.sin(el * 0.5) * 1.5 : 0;
		double sk = k * (m.finished ? Math.max(0, 1 - fin / 20.0) : 1);
		if (sk > 0.01) {
			if (blade != null) {
				drawSpriteSword(p, blade, sx, guideTop + 4 + drop + wait, sk, since >= 0 && since < 4);
			} else {
				drawSword(p, sx, top - 14 + drop + wait, sk, since >= 0 && since < 4);
			}
			// where it would cut: a faint line down from the blade
			if (m.running && el >= m.lead) {
				for (int y = (fs != null ? footY : top + 6); y < footY; y += 3) {
					rect(p, sx, y, sx + 1, y + 1, 0xFFFFFF, 0.22 * sk);
				}
			}
		}

		// ---- the words and the plaque ----
		int done = 0;
		for (int r : m.result) {
			if (r >= 0) {
				done++;
			}
		}
		String head = m.title.isEmpty() ? Tr.s("Нарежь продукт", "Chop the food") : Tr.s("Нарежь: ", "Chop: ") + m.title + (m.pieces > 1 ? " ×" + m.pieces : "");
		if (m.finished) {
			head = m.grade == 2 ? Tr.s("Ровная нарезка!", "An even cut!") : m.grade == 1 ? Tr.s("Нарезано неплохо", "Cut well enough") : Tr.s("Рваная нарезка", "A ragged cut");
		}
		int headCol = m.finished ? (m.grade == 2 ? GREEN : m.grade == 1 ? YELLOW : MUTED) : GOLD;
		p.text(head, cx - p.width(head, true) / 2, headY, argb(headCol, k), true);
		if (m.finished) {
			String q = m.quality + "%  " + Tr.s("Разрезов: ", "Cuts: ") + countGood(m) + "/" + marks;
			p.text(q, cx - p.width(q, false) / 2, subY, argb(MUTED, k), false);
		} else {
			String sub = Tr.s("Разрезов: ", "Cuts: ") + done + "/" + marks;
			p.text(sub, cx - p.width(sub, false) / 2, subY, argb(MUTED, k), false);
		}
		// the plaque of the hint under the board
		int px0 = cx - 100;
		int py0 = plaqueY;
		rect(p, px0 - 1, py0 - 1, px0 + 201, py0 + 15, 0x000000, 0.55 * k);
		rect(p, px0, py0, px0 + 200, py0 + 14, 0x221C14, k);
		rect(p, px0, py0, px0 + 200, py0 + 1, 0xB0823C, k);
		rect(p, px0, py0 + 13, px0 + 200, py0 + 14, 0x785628, k);
		String hint;
		int hintCol;
		if (m.finished) {
			hint = Tr.s("Забери нарезку пустой рукой", "Take the chopped food with an empty hand");
			hintCol = GREEN;
		} else if (m.running && el < m.lead) {
			hint = Tr.s("Приготовься: ", "Get ready: ") + (int) Math.ceil((m.lead - el) / 4.0);
			hintCol = FAINT;
		} else {
			hint = Tr.s("Клик мечом, когда он над золотой меткой", "Click when the sword is over a golden mark");
			hintCol = MUTED;
		}
		p.text(hint, cx - p.width(hint, false) / 2, py0 + 3, argb(hintCol, k), false);
		// pips: one per mark
		for (int i = 0; i < marks; i++) {
			int col = m.result[i] < 0 ? 0x3C3224 : markColour(m.result[i]);
			int pxx = cx - marks * 4 + i * 8;
			rect(p, pxx, py0 + 17, pxx + 6, py0 + 21, 0x000000, 0.6 * k);
			rect(p, pxx + 1, py0 + 18, pxx + 5, py0 + 20, col, k);
		}
	}

	private static int countGood(Model m) {
		int n = 0;
		for (int r : m.result) {
			if (r == CLEAN || r == FAIR) {
				n++;
			}
		}
		return n;
	}

	// ---- vanilla sprites -------------------------------------------------------------------------------------

	/** Where the texture of a food is: items have a flat one, plants and mushrooms the one of their block. */
	private static Sprite foodSprite(Pen p, Model m) {
		if (m.item.isEmpty()) {
			return null;
		}
		String n = m.item.contains(":") ? m.item.substring(m.item.indexOf(':') + 1) : m.item;
		String[] paths = {"textures/item/" + n + ".png", "textures/block/" + n + ".png", "textures/block/" + n + "_top.png", "textures/block/" + n + "_side.png"};
		for (String path : paths) {
			int[] px = p.sprite(path);
			if (px != null) {
				if (path.startsWith("textures/block/") && (n.contains("fern") || n.endsWith("grass"))) {
					px = tinted(px, 0xB4F08C);
				}
				return Sprite.of(px);
			}
		}
		return null;
	}

	private static Sprite swordSprite(Pen p) {
		return Sprite.of(p.sprite("textures/item/iron_sword.png"));
	}

	private static int[] tinted(int[] px, int rgb) {
		int[] out = new int[px.length];
		for (int i = 0; i < px.length; i++) {
			int c = px[i];
			int r = ((c >> 16) & 255) * ((rgb >> 16) & 255) / 255;
			int g = ((c >> 8) & 255) * ((rgb >> 8) & 255) / 255;
			int b = (c & 255) * (rgb & 255) / 255;
			out[i] = (c & 0xFF000000) | r << 16 | g << 8 | b;
		}
		return out;
	}

	/** One piece of a sprite food: its pixels from card pixel {@code xa} to {@code xb} (across the food), with a pale cut face at a cut side. */
	private static void drawSpritePiece(Pen p, Sprite fs, int baseX, int xa, int xb, boolean cutLeft, boolean cutRight, int footY, int liftY, double k) {
		int s = SPRITE_S;
		int topY = footY - fs.h() * s + liftY;
		for (int row = 0; row < fs.h(); row++) {
			for (int col = 0; col < fs.w(); col++) {
				int c = fs.at(fs.minX() + col, fs.minY() + row);
				int al = c >>> 24;
				if (al < 40) {
					continue;
				}
				int a = Math.max(xa, col * s);
				int b = Math.min(xb, (col + 1) * s);
				if (b <= a) {
					continue;
				}
				int y = topY + row * s;
				int rgb = c & 0xFFFFFF;
				rect(p, baseX + a, y, baseX + b, y + s, rgb, k);
				if (cutLeft && a < xa + 2) {
					rect(p, baseX + a, y, baseX + Math.min(b, xa + 2), y + s, 0xFFFFFF, 0.38 * k);
				}
				if (cutRight && b > xb - 1) {
					rect(p, baseX + Math.max(a, xb - 1), y, baseX + b, y + s, 0x000000, 0.45 * k);
				}
			}
		}
	}

	/** The iron sword of the game, turned so that the tip points down at (x, y): each pixel of the card looks up the pixel of the sprite it is. */
	private static void drawSpriteSword(Pen p, Sprite sw, double x, double y, double k, boolean flash) {
		final double scale = 2.4;
		final int cell = 2;
		final double cos = -Math.sqrt(0.5), sin = Math.sqrt(0.5);
		double ax = sw.maxX() + 1, ay = sw.minY();
		int ix = (int) Math.round(x), iy = (int) Math.round(y);
		int reach = (int) Math.ceil(24 * scale / cell);
		int length = (int) Math.ceil(24 * scale / cell);
		for (int j = -length; j <= 1; j++) {
			int runStart = 0, runCol = -1;
			for (int i = -reach; i <= reach + 1; i++) {
				int col = -1;
				if (i <= reach) {
					double dx = (i + 0.5) * cell, dy = (j + 0.5) * cell;
					double sx = ax + (dx * cos + dy * sin) / scale;
					double sy = ay + (-dx * sin + dy * cos) / scale;
					int tx = (int) Math.floor(sx), ty = (int) Math.floor(sy);
					if (tx >= 0 && tx < 16 && ty >= 0 && ty < 16) {
						int c = sw.at(tx, ty);
						if ((c >>> 24) > 40) {
							col = flash ? mix(c & 0xFFFFFF, 0xFFFFFF, 0.5) : c & 0xFFFFFF;
						}
					}
				}
				if (col != runCol) {
					if (runCol >= 0) {
						rect(p, ix + runStart * cell, iy + j * cell, ix + i * cell, iy + (j + 1) * cell, runCol, k);
					}
					runCol = col;
					runStart = i;
				}
			}
		}
	}

	/** A vanilla-looking iron sword with its tip at (x, y) pointing down. */
	private static void drawSword(Pen p, double x, double y, double k, boolean flash) {
		int ix = (int) Math.round(x);
		int iy = (int) Math.round(y);
		// outline
		rect(p, ix - 5, iy - 31, ix + 6, iy - 3, 0x000000, 0.5 * k);
		rect(p, ix - 4, iy - 1, ix + 5, iy + 1, 0x000000, 0.3 * k);
		// the blade narrows to the tip
		for (int r = 0; r < 28; r++) {
			int hw = r < 3 ? 1 + r / 2 : 3;
			int yy = iy - r;
			int[] cols = {0x6E7378, 0xD6DADF, 0xF2F4F6, 0xAEB2B8, 0x8E9298};
			for (int c = -hw; c <= hw; c++) {
				int idx = Math.max(0, Math.min(4, c + 2 + (hw < 3 ? 0 : 0)));
				int col = cols[idx];
				if (flash) {
					col = mix(col, 0xFFFFFF, 0.6);
				}
				rect(p, ix + c, yy - 1, ix + c + 1, yy, col, k);
			}
		}
		rect(p, ix, iy - 26, ix + 1, iy - 3, 0xFFFFFF, 0.55 * k);
		// the guard and the handle
		rect(p, ix - 8, iy - 31, ix + 9, iy - 28, 0x3A2A12, k);
		rect(p, ix - 7, iy - 31, ix + 8, iy - 29, 0x9A7B3C, k);
		rect(p, ix - 7, iy - 31, ix + 8, iy - 30, 0xC9A55A, k);
		rect(p, ix - 1, iy - 40, ix + 2, iy - 31, 0x2B1B0A, k);
		rect(p, ix, iy - 40, ix + 1, iy - 31, 0x7A5428, k);
		rect(p, ix - 1, iy - 38, ix + 2, iy - 37, 0x4E341E, k);
		rect(p, ix - 1, iy - 35, ix + 2, iy - 34, 0x4E341E, k);
		rect(p, ix - 2, iy - 43, ix + 3, iy - 40, 0x3A3F45, k);
		rect(p, ix - 1, iy - 43, ix + 2, iy - 41, 0x8E9298, k);
	}

	// ---- the foods -------------------------------------------------------------------------------------------

	private static int foodColour(Model m) {
		return switch (m.food) {
			case CARROT -> 0xF0821E;
			case POTATO -> 0xC9A45C;
			case BEET -> 0x8A1F3D;
			case PUMPKIN -> 0xD9751E;
			case MUSHROOM -> 0x8B6B4A;
			case GREENS -> 0x4F8A3A;
			case BREAD -> 0xC18A3D;
			case APPLE -> 0xC0392B;
			case MELON -> 0xE0554B;
			default -> m.colour != 0 ? m.colour : 0xC8A15A;
		};
	}

	/** The shape of a food along its length: {top, bottom} of the body as a share of its height (0 top, 1 bottom), or null where there is none. */
	private static double[] profile(Model m, double u) {
		double e = 2 * u - 1;
		switch (m.food) {
			case CARROT: {
				double th = 0.92 - 0.76 * Math.pow(u, 0.9);
				return new double[] {0.97 - th, 0.97};
			}
			case FISH: {
				if (u > 0.84) {
					double w = 0.18 + (u - 0.84) / 0.16 * 0.62;
					return new double[] {0.52 - w / 2, 0.52 + w / 2};
				}
				double th = Math.pow(Math.sin(Math.PI * Math.min(1, (u + 0.02) / 0.9)), 0.6) * 0.82;
				return new double[] {0.55 - th / 2, 0.55 + th / 2};
			}
			case MEAT: {
				double round = Math.min(1, Math.min(u, 1 - u) * 14);
				double th = 0.62 + 0.3 * Math.sqrt(Math.max(0, round));
				return new double[] {0.97 - th, 0.97};
			}
			case MUSHROOM: {
				double cap = Math.pow(Math.max(0, 1 - Math.pow(e, 2)), 0.45);
				double top = 0.62 - cap * 0.58;
				return new double[] {top, 0.97};
			}
			case BREAD: {
				double th = 0.55 + 0.4 * Math.pow(Math.max(0, 1 - Math.pow(e, 4)), 0.5);
				return new double[] {0.97 - th, 0.97};
			}
			case MELON: {
				double th = 0.9 * Math.pow(Math.max(0, 1 - Math.pow(e, 2)), 0.35);
				return new double[] {0.05 + 0.0 * th, 0.05 + th};
			}
			case GREENS: {
				double noise = (hash((int) (u * 60), 3, 4) % 100) / 100.0;
				double th = 0.45 + 0.35 * Math.pow(Math.max(0, 1 - Math.pow(e, 2)), 0.5) + 0.15 * noise;
				return new double[] {0.97 - th, 0.97};
			}
			default: {
				double th = 0.9 * Math.pow(Math.max(0, 1 - Math.pow(e, 2)), 0.42);
				return new double[] {0.97 - th, 0.97};
			}
		}
	}

	/** The colour of the food at a point of its body (u along, v across, 0 at the top), 0 for the outline. */
	private static int surface(Model m, double u, double v, double top, double bottom, int px, int py) {
		double rel = (v - top) / Math.max(0.001, bottom - top);
		int base = foodColour(m);
		int light = mix(base, 0xFFFFFF, 0.28);
		int dark = mix(base, 0x000000, 0.28);
		int col = rel < 0.22 ? light : rel > 0.78 ? dark : base;
		int n = hash(px, py, 17) % 100;
		if (n < 9) {
			col = mix(col, 0x000000, 0.10);
		} else if (n > 93) {
			col = mix(col, 0xFFFFFF, 0.10);
		}
		switch (m.food) {
			case CARROT -> {
				double ring = (u * 26) % 1.0;
				if (ring < 0.09 && rel > 0.15 && rel < 0.85 && (hash((int) (u * 26), 0, 3) % 3 != 0)) {
					col = mix(col, 0x000000, 0.22);
				}
			}
			case MEAT -> {
				int mc = mix(m.colour != 0 ? m.colour : 0xB5453F, 0x000000, 0.18);
				col = rel < 0.14 ? mix(0xF2E6D2, m.colour, 0.0) : mix(m.colour != 0 ? m.colour : 0xB5453F, rel > 0.7 ? 0x000000 : 0xFFFFFF, rel > 0.7 ? 0.18 : 0.06);
				if (n > 70 && hash(px / 3, py / 2, 5) % 5 == 0) {
					col = mix(col, 0xF7EBD9, 0.75);
				}
				if (rel > 0.88) {
					col = mc;
				}
			}
			case FISH -> {
				col = rel > 0.62 ? mix(0xF3E9D8, base, 0.25) : rel < 0.32 ? mix(base, 0x2E3A4A, 0.45) : base;
				if (u < 0.78 && (int) (u * 52 + rel * 3) % 4 == 0 && rel < 0.6) {
					col = mix(col, 0x000000, 0.10);
				}
				if (u > 0.84) {
					col = mix(base, 0x000000, 0.18 + (u - 0.84));
				}
				if (u > 0.05 && u < 0.085 && rel > 0.28 && rel < 0.42) {
					col = 0x101014;
				}
				if (u > 0.19 && u < 0.21) {
					col = mix(col, 0x000000, 0.25);
				}
			}
			case POTATO -> {
				if (hash((int) (u * 40), (int) (v * 20), 8) % 53 == 0) {
					col = 0x6B4E22;
				}
			}
			case BEET -> {
				double ring = Math.abs(Math.sin(u * 40 + rel * 3));
				if (ring < 0.08) {
					col = mix(col, 0xD94A78, 0.35);
				}
			}
			case PUMPKIN -> {
				double ridge = Math.abs(Math.sin(u * Math.PI * 9));
				col = ridge < 0.14 ? mix(base, 0x000000, 0.30) : ridge > 0.9 ? mix(base, 0xFFFFFF, 0.12) : col;
			}
			case MUSHROOM -> {
				double e = 2 * u - 1;
				double cap = Math.pow(Math.max(0, 1 - e * e), 0.45);
				double capBottom = 0.62 - cap * 0.58 + cap * 0.42;
				if (v > capBottom || Math.abs(e) > 0.97) {
					col = rel > 0.0 && v > 0.64 ? (u > 0.28 && u < 0.72 ? mix(0xEADFC6, 0x000000, rel > 0.85 ? 0.12 : 0) : 0) : mix(0xD9C9A5, 0x000000, 0.1);
					if (col == 0) {
						return -1;
					}
				} else {
					col = rel < 0.25 ? 0xA9784A : 0x8B5E3A;
					if (hash((int) (u * 24), (int) (v * 12), 9) % 11 == 0) {
						col = 0xC9AC84;
					}
				}
			}
			case GREENS -> {
				int leaf = (int) (u * 32 + rel * 5);
				col = leaf % 5 == 0 ? mix(base, 0xFFFFFF, 0.25) : leaf % 7 == 0 ? mix(base, 0x000000, 0.25) : col;
			}
			case BREAD -> {
				col = rel < 0.22 ? mix(0xC18A3D, 0xFFFFFF, 0.16) : rel > 0.86 ? 0xA06A2A : 0xC9944A;
				if (rel < 0.4 && ((int) (u * 40 + rel * 10)) % 9 == 0) {
					col = mix(col, 0xF2D49A, 0.5);
				}
			}
			case APPLE -> {
				if (rel < 0.3 && u > 0.2 && u < 0.33) {
					col = mix(col, 0xFFFFFF, 0.45);
				}
			}
			case MELON -> {
				col = rel > 0.84 ? 0x1F7A2E : rel > 0.74 ? 0xD8F2C0 : rel < 0.5 ? mix(0xE8665B, 0xFFFFFF, 0.08) : 0xE0554B;
				if (rel > 0.2 && rel < 0.7 && hash((int) (u * 20), (int) (rel * 7), 13) % 14 == 0) {
					col = 0x251B1B;
				}
			}
			default -> {
			}
		}
		return col;
	}

	/** One column of a piece: the body of the food at this place, with an outline, and the pale cut face next to a cut. */
	private static void drawColumn(Pen p, Model m, int sx, int localX, int xa, int xb, boolean cutLeft, boolean cutRight, int top, int footY, int liftY, double k) {
		double u = (localX + 0.5) / (TRACK * PX);
		double[] pr = profile(m, u);
		int h = footY - top;
		double yTop = top + pr[0] * h + liftY;
		double yBot = top + pr[1] * h + liftY;
		if (yBot - yTop < 1) {
			return;
		}
		boolean edgeL = cutLeft && localX - xa < 2;
		boolean edgeR = cutRight && xb - 1 - localX < 2;
		int y = (int) Math.round(yTop);
		int yEnd = (int) Math.round(yBot);
		int run = -2;
		int runStart = y;
		for (int yy = y; yy <= yEnd; yy++) {
			int col;
			boolean outline = yy == y || yy == yEnd;
			if (yy > yEnd) {
				col = -1;
			} else if (outline) {
				col = mix(foodColour(m), 0x000000, 0.65);
			} else {
				double v = (yy - top - liftY) / (double) h;
				col = surface(m, u, v, pr[0], pr[1], sx, yy);
				if (col >= 0 && (edgeL || edgeR)) {
					boolean last = (edgeL && localX - xa == 0) || (edgeR && xb - 1 - localX == 0);
					col = last ? mix(foodColour(m), 0x000000, 0.65) : mix(foodColour(m), 0xFFF3D6, 0.55 - 0.15 * ((yy * 7) % 3));
				}
			}
			if (col != run) {
				if (run >= 0) {
					rect(p, sx, runStart, sx + 1, yy, run, k);
				}
				run = col;
				runStart = yy;
			}
		}
		if (run >= 0) {
			rect(p, sx, runStart, sx + 1, yEnd + 1, run, k);
		}
	}

	/** What sticks out of the left end of some foods: the green of a carrot, the leaves of a beet, the stem of a pumpkin, the tail's fin. */
	private static void decorLeft(Pen p, Model m, int sx, int top, int footY, int liftY, double k) {
		int h = footY - top;
		switch (m.food) {
			case CARROT -> {
				int by = top + (int) (0.05 * h) + liftY;
				for (int i = 0; i < 4; i++) {
					int lx = sx - 3 - i * 2;
					rect(p, lx, by + 6 - i * 3, lx + 5, by + 9 - i * 3, i % 2 == 0 ? 0x3E8E2E : 0x56B040, k);
					rect(p, lx, by + 9 - i * 3, lx + 5, by + 10 - i * 3, 0x1F4A18, k);
				}
				rect(p, sx - 1, top + (int) (0.3 * h) + liftY, sx + 1, top + (int) (0.9 * h) + liftY, 0x2B6A1E, k);
			}
			case BEET -> {
				for (int i = 0; i < 3; i++) {
					rect(p, sx - 8 - i * 2, top + 8 + i * 4 + liftY, sx, top + 11 + i * 4 + liftY, i % 2 == 0 ? 0x3E7A2E : 0x6A2B3A, k);
				}
			}
			default -> {
			}
		}
	}
}
