package pro.minehouse.menu.ui;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.InputConstants;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import pro.minehouse.menu.MinehouseMenu;
import pro.minehouse.menu.Tr;
import pro.minehouse.menu.wardrobe.Wardrobe;

/**
 * The building instruction on the screen: a small card that stays while the player builds. It shows one layer of a
 * structure at a time (seen from above, a block a cell), what that layer needs, and a 3D model of everything up to it.
 * The server (brewery-mod, {@code SchemaCard}) sends the finished build; layers are its heights.
 *
 * <p>While playing the keys turn the layers and hide the card. The setup key opens {@link Setup}: the same card with
 * the mouse free, where it is dragged, resized and the model turned.
 */
public final class BuildCard {
	public record Payload(String title, String scene) implements CustomPacketPayload {
		static final Type<Payload> TYPE = new Type<>(Identifier.fromNamespaceAndPath("minehouse-brewery", "build_card"));
		static final StreamCodec<FriendlyByteBuf, Payload> CODEC = CustomPacketPayload.codec(
				(p, buf) -> {
					buf.writeUtf(p.title(), 256);
					buf.writeUtf(p.scene(), 262144);
				},
				buf -> new Payload(buf.readUtf(256), buf.readUtf(262144)));

		@Override
		public Type<Payload> type() {
			return TYPE;
		}
	}

	/** The same card for the stoves of the cooking mod: the same scene, another channel. */
	public record Stove(String title, String scene) implements CustomPacketPayload {
		static final Type<Stove> TYPE = new Type<>(Identifier.fromNamespaceAndPath("minehouse-cooking", "build_card"));
		static final StreamCodec<FriendlyByteBuf, Stove> CODEC = CustomPacketPayload.codec(
				(p, buf) -> {
					buf.writeUtf(p.title(), 256);
					buf.writeUtf(p.scene(), 262144);
				},
				buf -> new Stove(buf.readUtf(256), buf.readUtf(262144)));

		@Override
		public Type<Stove> type() {
			return TYPE;
		}
	}

	/** One block of the build. */
	private record Cell(int x, int y, int z, Item item) {
	}

	private static final float MIN_SIZE = 0.7F;
	private static final float MAX_SIZE = 2.0F;
	private static final int PAD = 6;
	private static final int CELL = 18;

	private static String title = "";
	private static final List<Cell> cells = new ArrayList<>();
	private static JsonObject scene;
	private static int width = 1, depth = 1, height = 1;
	private static int layer;
	private static boolean loaded, hidden;
	private static UiStage stage = new UiStage();

	/** Where the card is (-1: not moved yet, it goes to the right edge) and how big. Kept in the config. */
	private static int px = -1, py = 8;
	private static float size = 1F;

	/** The parts of the card as last drawn, for the mouse: {x0, y0, x1, y1}. */
	private static int[] cardBox = new int[4], headBox = new int[4], stageBox = new int[4];
	private static final Map<String, int[]> buttons = new LinkedHashMap<>();

	private static KeyMapping next, previous, setup, toggle;

	private BuildCard() {
	}

	public static void init() {
		PayloadTypeRegistry.clientboundPlay().register(Payload.TYPE, Payload.CODEC);
		ClientPlayNetworking.registerGlobalReceiver(Payload.TYPE, (p, ctx) -> ctx.client().execute(() -> receive(p)));
		PayloadTypeRegistry.clientboundPlay().register(Stove.TYPE, Stove.CODEC);
		ClientPlayNetworking.registerGlobalReceiver(Stove.TYPE, (p, ctx) -> ctx.client().execute(() -> receive(new Payload(p.title(), p.scene()))));
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> loaded = false);
		HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("minehouse-menu", "build_card"), BuildCard::hud);
		next = key("key.minehouse.build_next", InputConstants.KEY_RIGHT);
		previous = key("key.minehouse.build_previous", InputConstants.KEY_LEFT);
		setup = key("key.minehouse.build_setup", InputConstants.KEY_UP);
		toggle = key("key.minehouse.build_hide", InputConstants.KEY_DOWN);
		ClientTickEvents.END_CLIENT_TICK.register(BuildCard::tick);
		load();
	}

	private static KeyMapping key(String name, int code) {
		return KeyMappingHelper.registerKeyMapping(new KeyMapping(name, code, Wardrobe.CATEGORY));
	}

	private static void tick(Minecraft mc) {
		while (next.consumeClick()) turn(1);
		while (previous.consumeClick()) turn(-1);
		while (toggle.consumeClick()) {
			if (!loaded) continue;
			// First press hides the card, the next one (while hidden) closes it for good until the server sends it again.
			if (hidden) {
				loaded = false;
				hidden = false;
			} else {
				hidden = true;
			}
		}
		while (setup.consumeClick()) {
			if (loaded && mc.gui.screen() == null) {
				hidden = false;
				mc.gui.setScreen(new Setup());
			}
		}
	}

	private static void receive(Payload p) {
		try {
			JsonObject root = JsonParser.parseString(p.scene()).getAsJsonObject();
			List<Cell> read = new ArrayList<>();
			int top = 0;
			for (JsonElement e : root.getAsJsonArray("parts")) {
				JsonObject o = e.getAsJsonObject();
				String state = o.getAsJsonArray("pieces").get(0).getAsJsonObject().get("state").getAsString();
				Item item = BlockStateParser.parseForBlock(BuiltInRegistries.BLOCK, state, false).blockState().getBlock().asItem();
				Cell cell = new Cell(o.get("x").getAsInt(), o.get("y").getAsInt(), o.get("z").getAsInt(), item);
				top = Math.max(top, cell.y());
				read.add(cell);
			}
			if (read.isEmpty()) return;
			cells.clear();
			cells.addAll(read);
			scene = root;
			width = Math.max(1, root.get("sw").getAsInt());
			depth = Math.max(1, root.get("sd").getAsInt());
			height = top + 1;
			title = p.title();
			layer = 0;
			stage = new UiStage();
			show();
			loaded = true;
			hidden = false;
		} catch (RuntimeException | com.mojang.brigadier.exceptions.CommandSyntaxException e) {
			MinehouseMenu.LOG.warn("Build card: can't read the instruction", e);
		}
	}

	private static void turn(int by) {
		if (!loaded || hidden) return;
		int to = Mth.clamp(layer + by, 0, height - 1);
		if (to != layer) {
			layer = to;
			show();
		}
	}

	/** The 3D model holds the layers up to the current one. */
	private static void show() {
		JsonArray parts = new JsonArray();
		for (JsonElement e : scene.getAsJsonArray("parts")) {
			if (e.getAsJsonObject().get("y").getAsInt() <= layer) parts.add(e);
		}
		JsonObject node = new JsonObject();
		node.addProperty("sw", width);
		node.addProperty("sd", depth);
		node.addProperty("sh", height);
		node.add("parts", parts);
		stage.update(node);
	}

	private static void resize(float by) {
		size = Mth.clamp(size + by, MIN_SIZE, MAX_SIZE);
	}

	// ------------------------------------------------------------------ drawing

	private static void hud(GuiGraphicsExtractor g, DeltaTracker delta) {
		if (loaded && !hidden && !(Minecraft.getInstance().gui.screen() instanceof Setup)) draw(g, false);
	}

	private static void box(GuiGraphicsExtractor g, int x0, int y0, int x1, int y1, int fill, int border) {
		g.fill(x0, y0, x1, y1, border);
		g.fill(x0 + 1, y0 + 1, x1 - 1, y1 - 1, fill);
	}

	private static void button(GuiGraphicsExtractor g, Font font, String id, String label, int x, int y, int w) {
		box(g, x, y, x + w, y + 14, 0xFF18181B, 0xFF3F3F46);
		g.text(font, Component.literal(label), x + (w - font.width(label)) / 2, y + 3, 0xFFFAFAFA, false);
		buttons.put(id, new int[] {x, y, x + w, y + 14});
	}

	private static void draw(GuiGraphicsExtractor g, boolean setting) {
		Font font = Minecraft.getInstance().font;
		Map<Item, Integer> need = new LinkedHashMap<>();
		for (Cell c : cells) {
			if (c.y() == layer) need.merge(c.item(), 1, Integer::sum);
		}
		int w = Math.max(Math.round(150 * size), Math.max(width * CELL + 2 * PAD, 140));
		List<String> hint = new ArrayList<>();
		if (setting) {
			hint.add(Tr.s("Тяни заголовок: двигать", "Drag the title to move"));
			hint.add(Tr.s("Тяни модель: крутить", "Drag the model to turn"));
			hint.add(Tr.s("Колесо: размер, Esc: готово", "Wheel: size, Esc: done"));
		} else {
			hint.add(name(previous) + " / " + name(next) + Tr.s(": слои", ": layers"));
			hint.add(name(setup) + Tr.s(": настроить", ": set up"));
			hint.add(name(toggle) + Tr.s(": скрыть, ещё раз: закрыть", ": hide, again: close"));
		}
		int planH = depth * CELL;
		int rest = PAD + 12 + 12 + planH + 4 + need.size() * 17 + 4 + (setting ? 18 : 0) + hint.size() * 10 + PAD;
		int stageH = Mth.clamp(g.guiHeight() - rest - 8, 40, Math.round(100 * size));
		int h = rest + stageH + 4;
		int x = px < 0 ? g.guiWidth() - w - 8 : px;
		x = Mth.clamp(x, 0, Math.max(0, g.guiWidth() - w));
		int y = Mth.clamp(py, 0, Math.max(0, g.guiHeight() - h));
		cardBox = new int[] {x, y, x + w, y + h};
		headBox = new int[] {x, y, x + w, y + PAD + 24};
		buttons.clear();
		box(g, x, y, x + w, y + h, 0xE009090B, setting ? 0xFF22D3EE : 0xFF3F3F46);

		int cy = y + PAD;
		g.text(font, Component.literal(font.plainSubstrByWidth(title, w - 2 * PAD)), x + PAD, cy, 0xFFFAFAFA, false);
		cy += 12;
		g.text(font, Component.literal(Tr.s("Слой ", "Layer ") + (layer + 1) + Tr.s(" из ", " of ") + height), x + PAD, cy, 0xFFFFC857, false);
		cy += 12;

		// The layer from above; the block under a free cell shows faintly where one is standing already.
		int gx = x + (w - width * CELL) / 2;
		for (int cx = 0; cx < width; cx++) {
			for (int cz = 0; cz < depth; cz++) {
				boolean under = false;
				for (Cell c : cells) {
					if (c.x() == cx && c.z() == cz && c.y() == layer - 1) under = true;
				}
				box(g, gx + cx * CELL, cy + cz * CELL, gx + (cx + 1) * CELL, cy + (cz + 1) * CELL, under ? 0xFF3F3F46 : 0xFF18181B, 0xFF27272A);
			}
		}
		for (Cell c : cells) {
			if (c.y() == layer) g.item(new ItemStack(c.item()), gx + c.x() * CELL + 1, cy + c.z() * CELL + 1);
		}
		cy += planH + 4;

		for (Map.Entry<Item, Integer> e : need.entrySet()) {
			ItemStack stack = new ItemStack(e.getKey());
			g.item(stack, x + PAD, cy);
			String line = "×" + e.getValue() + " " + stack.getHoverName().getString();
			g.text(font, Component.literal(font.plainSubstrByWidth(line, w - 2 * PAD - 20)), x + PAD + 20, cy + 4, 0xFFD4D4D8, false);
			cy += 17;
		}
		cy += 4;

		stageBox = new int[] {x + PAD, cy, x + w - PAD, cy + stageH};
		stage(g, stageBox);
		cy += stageH + 4;

		if (setting) {
			int bw = (w - 2 * PAD - 4 * 3) / 5;
			button(g, font, "previous", "‹", x + PAD, cy, bw);
			button(g, font, "next", "›", x + PAD + (bw + 3), cy, bw);
			button(g, font, "smaller", "−", x + PAD + 2 * (bw + 3), cy, bw);
			button(g, font, "bigger", "+", x + PAD + 3 * (bw + 3), cy, bw);
			button(g, font, "close", "✕", x + PAD + 4 * (bw + 3), cy, bw);
			cy += 18;
		}
		for (String line : hint) {
			g.text(font, Component.literal(font.plainSubstrByWidth(line, w - 2 * PAD)), x + PAD, cy, 0xFF71717A, false);
			cy += 10;
		}
	}

	private static String name(KeyMapping key) {
		return key.getTranslatedKeyMessage().getString();
	}

	private static void stage(GuiGraphicsExtractor g, int[] at) {
		box(g, at[0], at[1], at[2], at[3], 0xFF0C0C10, 0xFF27272A);
		int w = at[2] - at[0];
		int h = at[3] - at[1];
		// The same fit as the window's stage (UiScreen.stage): the whole height of the build, tipped by the pitch.
		float span = (float) Math.sqrt(width * width + depth * depth);
		double tip = Math.toRadians(stage.pitch);
		float tall = (float) (height * Math.cos(tip) + span * Math.sin(tip));
		float scale = Math.min(Math.min(w, h * 1.4F) * 0.78F / Math.max(1F, span), (h - 8F) / Math.max(1F, tall));
		float lift = (float) (height * Math.cos(tip) / 2.0);
		g.guiRenderState.addPicturesInPictureState(new StageRenderer.State(stage.frame(System.currentTimeMillis()), width, depth,
				stage.yaw, stage.pitch, lift, at[0] + 1, at[1] + 1, at[2] - 1, at[3] - 1, scale, g.scissorStack.peek()));
	}

	private static boolean inside(int[] box, double x, double y) {
		return x >= box[0] && x < box[2] && y >= box[1] && y < box[3];
	}

	// ------------------------------------------------------------------ the mouse

	/** The card with the mouse free; the world goes on behind it. */
	private static final class Setup extends Screen {
		private enum Drag {
			NONE, MOVE, TURN
		}

		private Drag drag = Drag.NONE;
		private double grabX, grabY;

		Setup() {
			super(Component.literal(BuildCard.title));
		}

		@Override
		public boolean isPauseScreen() {
			return false;
		}

		@Override
		public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
			// No dimming and no blur: the player sets the card against what they are building.
		}

		@Override
		public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
			if (!loaded) {
				onClose();
				return;
			}
			draw(g, true);
		}

		@Override
		public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
			double x = event.x();
			double y = event.y();
			for (Map.Entry<String, int[]> b : buttons.entrySet()) {
				if (!inside(b.getValue(), x, y)) continue;
				switch (b.getKey()) {
					case "previous" -> turn(-1);
					case "next" -> turn(1);
					case "smaller" -> BuildCard.resize(-0.15F);
					case "bigger" -> BuildCard.resize(0.15F);
					default -> onClose();
				}
				return true;
			}
			if (inside(stageBox, x, y)) {
				drag = Drag.TURN;
			} else if (inside(headBox, x, y)) {
				drag = Drag.MOVE;
				grabX = x - cardBox[0];
				grabY = y - cardBox[1];
			}
			return true;
		}

		@Override
		public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
			if (drag == Drag.TURN) {
				stage.yaw = Mth.wrapDegrees(stage.yaw + (float) dx * 1.5F);
				stage.pitch = Mth.clamp(stage.pitch + (float) dy, 0F, 90F);
			} else if (drag == Drag.MOVE) {
				px = Math.max(0, (int) (event.x() - grabX));
				py = Math.max(0, (int) (event.y() - grabY));
			}
			return true;
		}

		@Override
		public boolean mouseReleased(MouseButtonEvent event) {
			drag = Drag.NONE;
			return true;
		}

		@Override
		public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
			BuildCard.resize((float) Math.signum(scrollY) * 0.1F);
			return true;
		}

		@Override
		public boolean keyPressed(KeyEvent event) {
			if (next.matches(event)) {
				turn(1);
			} else if (previous.matches(event)) {
				turn(-1);
			} else if (setup.matches(event)) {
				onClose();
			} else {
				return super.keyPressed(event);
			}
			return true;
		}

		@Override
		public void removed() {
			save();
		}
	}

	// ------------------------------------------------------------------ the config

	private static Path file() {
		return FabricLoader.getInstance().getConfigDir().resolve("minehouse-build-card.properties");
	}

	private static void load() {
		if (!Files.exists(file())) return;
		try (Reader in = Files.newBufferedReader(file())) {
			Properties p = new Properties();
			p.load(in);
			px = Integer.parseInt(p.getProperty("x", "-1"));
			py = Integer.parseInt(p.getProperty("y", "8"));
			size = Mth.clamp(Float.parseFloat(p.getProperty("size", "1")), MIN_SIZE, MAX_SIZE);
		} catch (IOException | IllegalArgumentException e) {
			MinehouseMenu.LOG.warn("Build card: can't read {}", file(), e);
		}
	}

	private static void save() {
		Properties p = new Properties();
		p.setProperty("x", Integer.toString(px));
		p.setProperty("y", Integer.toString(py));
		p.setProperty("size", Float.toString(size));
		try (Writer out = Files.newBufferedWriter(file())) {
			p.store(out, "MineHouse build instruction card");
		} catch (IOException e) {
			MinehouseMenu.LOG.warn("Build card: can't write {}", file(), e);
		}
	}
}
