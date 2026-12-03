package pro.minehouse.menu.wardrobe;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import pro.minehouse.menu.Tr;

/**
 * The pouring game of the still (brewery-mod {@code PourGame}) for the client mod: a window with the still, its tap close up, the
 * vanilla bottle under it and the batch. The still pictures are high resolution textures (made by {@code tools/pour_art.js}); the liquid,
 * the stream, the mark, the flames and the words are drawn over them. The server says what a round is like and judges the clicks; the
 * level follows from the time by the same formula as {@code core.Pour.level}.
 */
public final class PourCard {
	private static final int W = 340, H = 206;
	private static final int OFF = 0, OPEN = 2, TOP_UP = 3, RESULT = 4, DONE = 5, SHUT_TOP_UP = 13;
	private static final int PERFECT = 0, GOOD = 1, FAIL = 2;
	private static final double PERFECT_HALF = 0.0375, GOOD_HALF = 0.11;
	private static final int[] BAD_OF_TWELVE = { 0, 1, 2, 4, 5 };
	private static final int GOLD = 0xFFC857, GREEN = 0x4ADE80, RED = 0xF87171, MUTED = 0xBDB3A4;
	/** The card goes away this long after the last word of the server, ticks. */
	private static final double LINGER = 200, LINGER_DONE = 80;
	/** The steps of the bottle from the top down: {y of the top of a step, half width}, from its bottom centre. */
	private static final int[][] STEPS = { { -52, 6 }, { -40, 10 }, { -36, 14 }, { -32, 18 }, { -28, 22 }, { -12, 18 }, { -8, 14 }, { -4, 10 }, { 0, 0 } };

	public record Payload(int state, int start, int target, int speed, boolean surge, int rounds, int bottles, int done, int colour)
			implements CustomPacketPayload {
		static final Type<Payload> TYPE = new Type<>(Identifier.fromNamespaceAndPath("minehouse-brewery", "pour"));
		static final StreamCodec<FriendlyByteBuf, Payload> CODEC = CustomPacketPayload.codec(
				(p, buf) -> {
					buf.writeVarInt(p.state());
					buf.writeVarInt(p.start());
					buf.writeVarInt(p.target());
					buf.writeVarInt(p.speed());
					buf.writeBoolean(p.surge());
					buf.writeVarInt(p.rounds());
					buf.writeVarInt(p.bottles());
					buf.writeVarInt(p.done());
					buf.writeVarInt(p.colour());
				},
				buf -> new Payload(buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readBoolean(), buf.readVarInt(),
						buf.readVarInt(), buf.readVarInt(), buf.readVarInt()));

		@Override
		public Type<Payload> type() {
			return TYPE;
		}
	}

	private static final Identifier CARD = texture("card"), BOTTLE = texture("bottle"), VALVE_CLOSED = texture("valve_closed"), VALVE_OPEN = texture("valve_open");

	private static Payload said;
	private static long saidAt;
	/** The level of the bottle and the mark as last known. */
	private static double level, target = 0.75;

	private PourCard() {
	}

	private static Identifier texture(String name) {
		return Identifier.fromNamespaceAndPath("minehouse-menu", "textures/pour/" + name + ".png");
	}

	static void init() {
		PayloadTypeRegistry.clientboundPlay().register(Payload.TYPE, Payload.CODEC);
		ClientPlayNetworking.registerGlobalReceiver(Payload.TYPE, (p, ctx) -> ctx.client().execute(() -> receive(p)));
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> said = null);
		HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("minehouse-menu", "pour_card"), PourCard::extract);
	}

	private static void receive(Payload p) {
		if (p.state() == OFF) {
			said = null;
			return;
		}
		if (p.state() != DONE) {
			level = p.start() / 10000.0;
			target = p.target() / 10000.0;
		}
		said = p;
		saidAt = System.nanoTime();
	}

	/** The server's core.Pour.level. */
	private static double levelAt(double start, double ticks, double speed, boolean surge) {
		double t = Math.max(0, ticks);
		double extra = 0;
		if (surge) {
			double whole = Math.floor(t / 18);
			extra = whole * 6 + Math.max(0, t - whole * 18 - 12);
		}
		return start + (t + extra) * speed;
	}

	private static int argb(int rgb, double alpha) {
		return ((int) Math.round(Math.max(0, Math.min(1, alpha)) * 255) << 24) | (rgb & 0xFFFFFF);
	}

	private static void rect(GuiGraphicsExtractor g, double x, double y, double w, double h, int rgb, double alpha) {
		int x0 = (int) Math.round(x), y0 = (int) Math.round(y);
		int x1 = (int) Math.round(x + w), y1 = (int) Math.round(y + h);
		if (x1 > x0 && y1 > y0) {
			g.fill(x0, y0, x1, y1, argb(rgb, alpha));
		}
	}

	/** A texture drawn at this place and size; the file is four times the size. */
	private static void picture(GuiGraphicsExtractor g, Identifier texture, int x, int y, int w, int h) {
		g.blit(RenderPipelines.GUI_TEXTURED, texture, x, y, 0.0F, 0.0F, w, h, w * 4, h * 4, w * 4, h * 4, 0xFFFFFFFF);
	}

	/** The vanilla bottle with its bottom centre at (x, y), filled to {@code share}. */
	private static void bottle(GuiGraphicsExtractor g, int x, int y, double share, int colour) {
		if (share > 0) {
			double top = y - 2 - Math.min(1, share) * 50;
			for (int i = 0; i + 1 < STEPS.length; i++) {
				double a = Math.max(top, y + STEPS[i][0]);
				double b = y + STEPS[i + 1][0];
				if (b > a) {
					rect(g, x - STEPS[i][1], a, STEPS[i][1] * 2, b - a, colour, 0.9);
					rect(g, x - STEPS[i][1] + 3, a, 4, b - a, 0xFFFFFF, 0.3);
				}
			}
		}
		picture(g, BOTTLE, x - 24, y - 62, 48, 64);
	}

	private static void text(GuiGraphicsExtractor g, Font font, String text, int x, int y, int colour) {
		g.text(font, Component.literal(text), x - font.width(text) / 2, y, argb(colour, 1), true);
	}

	private static int result(int done, int round) {
		return (done >> (round * 2) & 3) - 1;
	}

	/** The server's core.Pour.bad. */
	private static boolean bad(int done, int i, int bottles, int rounds) {
		int round = i * rounds / Math.max(1, bottles);
		if (result(done, round) != FAIL) {
			return false;
		}
		int before = 0;
		for (int r = 0; r < round; r++) {
			before += result(done, r) == FAIL ? 1 : 0;
		}
		int first = 0;
		while (first * rounds / Math.max(1, bottles) < round) {
			first++;
		}
		return i - first < spoiled(before + 1, bottles, rounds) - spoiled(before, bottles, rounds);
	}

	private static int spoiled(int fails, int bottles, int rounds) {
		if (fails <= 0) {
			return 0;
		}
		int step = Math.min(4, (int) Math.round(fails * 4.0 / rounds));
		return Math.max(1, (int) Math.round(BAD_OF_TWELVE[step] * bottles / 12.0));
	}

	private static void extract(GuiGraphicsExtractor g, DeltaTracker delta) {
		Payload p = said;
		if (p == null) {
			return;
		}
		double ticks = (System.nanoTime() - saidAt) / 5e7;
		if (ticks > (p.state() == DONE ? LINGER_DONE : LINGER)) {
			said = null;
			return;
		}
		boolean open = p.state() == OPEN || p.state() == TOP_UP;
		if (open) {
			level = Math.min(1, levelAt(p.start() / 10000.0, ticks, p.speed() / 10000.0, p.surge()));
		}
		Minecraft client = Minecraft.getInstance();
		Font font = client.font;
		float scale = Math.min(1.0F, Math.min((g.guiWidth() - 8) / (float) W, (g.guiHeight() - 8) / (float) H));
		g.pose().pushMatrix();
		g.pose().translate((g.guiWidth() - W * scale) / 2, (g.guiHeight() - H * scale) / 2);
		g.pose().scale(scale, scale);
		picture(g, CARD, 0, 0, W, H);

		int rounds = Math.max(1, p.rounds());
		int played = 0;
		while (played < rounds && result(p.done(), played) >= 0) {
			played++;
		}
		double time = System.nanoTime() / 1e9;
		// the fire under the still flickers
		for (int i = 0; i < 5; i++) {
			double h = 5 + 3 * Math.sin(time * 11 + i * 1.9);
			rect(g, 69 + i * 3, 145 - h, 2, h, i % 2 == 0 ? 0xFF8A1E : 0xFFD257, 0.8);
		}

		// ---- the tap close up
		int colour = p.colour() & 0xFFFFFF;
		boolean wide = p.surge() && open && ticks % 18 >= 12;
		bottle(g, 214, 140, level, colour);
		if (open) {
			int w = wide ? 5 : 3;
			double surface = 138 - level * 50;
			rect(g, 212 - w / 2.0, 67, w, surface - 67, colour, 0.9);
			rect(g, 212, 67, 1, surface - 67, 0xFFFFFF, 0.7);
			for (int i = 0; i < 6; i++) {
				double at = (time * 3 + i / 6.0) % 1;
				rect(g, 212 + (i - 3) * at * 4, surface - Math.sin(at * Math.PI) * 6, 1, 1, 0xFFFFFF, 1 - at);
			}
		}
		picture(g, open ? VALVE_OPEN : VALVE_CLOSED, 184, 28, 24, 24);
		if (p.state() != DONE && p.state() != RESULT) {
			rect(g, 182, 138 - (target + GOOD_HALF) * 50, 64, GOOD_HALF * 100, GREEN, 0.22);
			rect(g, 182, 138 - (target + PERFECT_HALF) * 50, 64, PERFECT_HALF * 100, GOLD, 0.6);
			rect(g, 248, 137 - target * 50, 8, 2, GOLD, 1);
			rect(g, 178, 137 - target * 50, 4, 2, GOLD, 1);
		}

		// ---- the batch: one small bottle each
		text(g, font, Tr.s("Партия", "Batch"), 303, 38, MUTED);
		int shown = Math.min(12, p.bottles());
		for (int i = 0; i < shown; i++) {
			int x = 279 + (i % 3) * 16;
			int y = 49 + (i / 3) * 24;
			int round = i * rounds / Math.max(1, p.bottles());
			int r = result(p.done(), round);
			rect(g, x, y, 15, 22, round == played && p.state() != DONE ? 0x4A3A1C : 0x1E1A18, 1);
			g.pose().pushMatrix();
			g.pose().translate(x + 7.5F, y + 20);
			g.pose().scale(0.28F, 0.28F);
			bottle(g, 0, 0, r >= 0 ? 0.78 : 0, colour);
			g.pose().popMatrix();
			if (r >= 0) {
				rect(g, x + 9, y + 2, 4, 4, bad(p.done(), i, p.bottles(), rounds) ? RED : r == PERFECT ? GOLD : GREEN, 1);
			}
		}

		// ---- the words
		text(g, font, Tr.s("РОЗЛИВ", "POURING"), W / 2, 9, GOLD);
		text(g, font, Tr.s("Раунд " + Math.min(played + 1, rounds) + " из " + rounds, "Round " + Math.min(played + 1, rounds) + " of " + rounds), W / 2, 20, MUTED);
		String line;
		int shade = 0xE4DDD0;
		int last = played > 0 ? result(p.done(), played - 1) : -1;
		if (p.state() == DONE) {
			int spoiltCount = 0;
			for (int i = 0; i < p.bottles(); i++) {
				spoiltCount += bad(p.done(), i, p.bottles(), rounds) ? 1 : 0;
			}
			line = spoiltCount > 0 ? Tr.s("Разлито, плохих бутылок: " + spoiltCount, "Poured, spoiled bottles: " + spoiltCount) : Tr.s("Всё разлито!", "All poured!");
			shade = spoiltCount > 0 ? RED : GREEN;
		} else if (p.state() == RESULT) {
			line = last == FAIL ? Tr.s("Раунд провален! Клик: дальше", "Round lost! Click to go on")
					: last == PERFECT ? Tr.s("Идеально! Клик: дальше", "Perfect! Click to go on") : Tr.s("Хорошо! Клик: дальше", "Nice! Click to go on");
			shade = last == FAIL ? RED : last == PERFECT ? GOLD : GREEN;
		} else if (p.state() == SHUT_TOP_UP) {
			line = Tr.s("Мало: долить можно только один раз", "Too little: you can top up only once");
			shade = 0xFB923C;
		} else {
			line = Tr.s("Клик: закрой кран на золотой отметке", "Click: shut the tap at the golden mark");
		}
		text(g, font, line, W / 2, 170, shade);
		if (p.surge() && open) {
			text(g, font, Tr.s("Струя плюётся рывками, не зевай", "The flow splutters, watch out"), W / 2, 184, 0xFB923C);
		} else if (played == 0 && p.state() != DONE) {
			text(g, font, Tr.s("Присядь и кликни: разлить без игры", "Sneak and click: pour without the game"), W / 2, 184, MUTED);
		}
		g.pose().popMatrix();
	}
}
