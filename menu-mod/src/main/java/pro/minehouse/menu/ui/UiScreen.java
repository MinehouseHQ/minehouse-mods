package pro.minehouse.menu.ui;

import java.net.URI;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import org.joml.Vector3fc;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomModelData;
import net.minecraft.world.item.component.DyedItemColor;
import net.minecraft.world.phys.Vec3;

import pro.minehouse.menu.explainer.Explainer;
import pro.minehouse.menu.explainer.ExplainerRenderer;
import pro.minehouse.menu.ui.UiTree.Node;
import pro.minehouse.menu.ui.UiTree.Theme;
import pro.minehouse.menu.wardrobe.Fitting;
import pro.minehouse.menu.wardrobe.WardrobePreview;

/**
 * A window the server described (see {@link UiNet}), drawn in the MineHouse style: floating zinc
 * cards with the Minecraft font, as the wardrobe of 1.24.0. Updates from the server keep the scroll
 * positions (by node id). With scene "fitting" the camera stands in front of the player in the
 * world, the panels hang beside them and dragging turns them round.
 */
public final class UiScreen extends Screen implements Fitting {
	private static final Identifier COIN = Identifier.fromNamespaceAndPath("minehouse-menu", "textures/gui/coin.png");
	private static final Identifier ENDER_COIN = Identifier.fromNamespaceAndPath("minehouse-menu", "textures/gui/ender_coin.png");
	private static final int EDGE = 8;

	private record Panel(String at, int width, Node node) {
	}

	private record Marker(String at, boolean active, String tooltip, JsonObject click) {
	}

	private JsonObject json;
	private String id;
	private int rev;
	private String scene;
	private String focus;
	/** Root "frame": "low" lowers the player in a fitting shot (the hanger rail is over them). */
	private String frame;
	/** Guide scenes (node "stage") by node id, kept across updates so their parts animate. */
	private final Map<String, UiStage> stages = new HashMap<>();
	/** The stage being turned by a drag (its node id), or null. */
	private String turning;
	/** Root "look": dragging over empty space turns the camera (a guide's scene in the world stays in view). */
	private boolean look;
	/** Where the hanger rail is scrolled to, in cards (eases toward the picked one). */
	private float railPos = Float.NaN;
	private long railNanos;
	private final List<Panel> panels = new ArrayList<>();
	private final List<Marker> markers = new ArrayList<>();
	private int linkFrom = -1;
	private String linkTo;
	private final List<String[]> hints = new ArrayList<>();
	private final Map<String, String> wear = new HashMap<>();
	private final Map<String, Integer> tint = new HashMap<>();

	/** Grid scroll by node id, kept across updates. */
	private final Map<String, Double> scrolls = new HashMap<>();
	private final Map<String, ItemStackRenderState> models = new HashMap<>();
	private final Map<String, ItemStack> items = new HashMap<>();
	private final Map<Node, Integer> grids = new IdentityHashMap<>();
	/**
	 * A panel taller than the screen scrolls with the wheel: its node stays as high as the screen allows and the content
	 * moves up. Per root node: the most it can scroll, and where it is now.
	 */
	private final Map<Node, double[]> scrollRoots = new IdentityHashMap<>();
	/** Where each tall panel is scrolled to (by its index), and how tall its content was then: another height is another page, back to the top. */
	private final Map<Integer, double[]> panelScroll = new HashMap<>();
	/** Text fields by node id: what was typed survives updates until the server sends another value. */
	private final Map<String, UiField> fields = new HashMap<>();
	/** Sliders by node id, kept the same way. */
	private final Map<String, UiSlider> sliders = new HashMap<>();
	/** Checkboxes and switches by node id, kept the same way. */
	private final Map<String, UiCheck> checks = new HashMap<>();
	/** Suggestions under the focused field (node "input" with "suggest"): shown, picked, where. */
	private List<String> suggestShown = List.of();
	private int suggestPick;
	private String suggestFor;
	private String suggestText;
	/** What the field held when a suggestion was taken: hidden until it changes. */
	private String suggestTaken;
	private int[] suggestBox;
	private JsonArray suggestSrc;
	private List<String> suggestAll = List.of();
	private static final int SUGGEST_ROW = 11;
	/** Timelines by node id, kept the same way. */
	private final Map<String, UiRange> ranges = new HashMap<>();
	/** The timeline being dragged (its node id), or null. */
	private String ranging;
	/** The slider being dragged (its node id), or null. */
	private String sliding;
	/** The field that takes the keyboard (its node id), or null. */
	private String focused;
	/** The field the mouse is selecting in (held down in it), null if none. */
	private String selectingField;
	/** Whether we asked the game for text input (see {@link #syncTextInput()}). */
	private boolean textInput;
	private boolean firstRead = true;

	private float previewYaw = 20;
	private float petYaw;
	private boolean dragging;
	private Boolean hudWasHidden;
	private boolean confirmingLink;
	private boolean closedByServer;
	private int[] markerXY = new int[0];
	private int barX0, barY0, barX1, barY1;

	/** Scene "wheel": the player wheel instead of panels. */
	private UiWheel wheel;
	private int wheelHover = -1;
	private float[] wheelGrow = new float[0];
	private final long openedAt = System.currentTimeMillis();
	/** The right button went down while this screen was up, or was already held when it opened (Shift + right click). */
	private boolean rightHeld = true;
	/** The wheel's own key (when it isn't the right button) is held; it opened the wheel, so it starts held. */
	private boolean keyHeld = InteractKey.custom();
	private boolean wheelChosen;
	/** Shift closes the wheel only once it was up: it is often still held from Shift + right click. */
	private boolean shiftArmed;
	/** Self-test: where the mouse is taken to be. */
	int[] testMouse;

	UiScreen(JsonObject json) {
		super(Component.literal(UiTree.str(json, "title", "")));
		read(json);
	}

	String id() {
		return id;
	}

	/** Self-test: what is in a field, or where a slider stands. */
	String fieldText(String field) {
		UiField f = fields.get(field);
		return f == null ? null : f.text;
	}

	String checkText(String check) {
		UiCheck c = checks.get(check);
		return c == null ? null : c.text();
	}

	String sliderText(String slider) {
		UiSlider sl = sliders.get(slider);
		return sl == null ? null : sl.text();
	}

	void update(JsonObject json) {
		read(json);
	}

	private void read(JsonObject json) {
		this.json = json;
		id = UiTree.str(json, "id", "");
		rev = UiTree.num(json, "rev", 0);
		scene = UiTree.str(json, "scene", "dim");
		focus = UiTree.str(json, "focus", "");
		frame = UiTree.str(json, "frame", "");
		look = json.has("look") && json.get("look").isJsonPrimitive() && json.get("look").getAsBoolean();
		panels.clear();
		markers.clear();
		hints.clear();
		wear.clear();
		tint.clear();
		for (JsonElement e : array(json, "panels")) {
			if (!e.isJsonObject()) continue;
			JsonObject p = e.getAsJsonObject();
			JsonObject node = p.has("node") && p.get("node").isJsonObject() ? p.getAsJsonObject("node") : new JsonObject();
			panels.add(new Panel(UiTree.str(p, "at", "center"), UiTree.num(p, "w", 160), UiTree.parse(node)));
		}
		for (JsonElement e : array(json, "markers")) {
			if (!e.isJsonObject()) continue;
			JsonObject m = e.getAsJsonObject();
			markers.add(new Marker(UiTree.str(m, "at", "head"), m.has("active") && m.get("active").getAsBoolean(),
					UiTree.str(m, "tooltip", null), m.has("click") && m.get("click").isJsonObject() ? m.getAsJsonObject("click") : null));
		}
		JsonObject link = json.has("link") && json.get("link").isJsonObject() ? json.getAsJsonObject("link") : null;
		linkFrom = link == null ? -1 : UiTree.num(link, "from", -1);
		linkTo = link == null ? null : UiTree.str(link, "to", null);
		for (JsonElement e : array(json, "hints")) {
			if (e.isJsonArray() && e.getAsJsonArray().size() >= 2) {
				String hintKey = e.getAsJsonArray().get(0).getAsString();
				// The server doesn't know which key the player gave the wheel: we do.
				if ("@interact".equals(hintKey)) hintKey = InteractKey.name();
				hints.add(new String[] {hintKey, e.getAsJsonArray().get(1).getAsString()});
			}
		}
		readFields();
		readStages();
		wheel = "wheel".equals(scene) && json.has("wheel") && json.get("wheel").isJsonObject() ? new UiWheel(json.getAsJsonObject("wheel")) : null;
		if (wheel != null && wheelGrow.length != wheel.slots.size()) wheelGrow = new float[wheel.slots.size()];
		JsonObject preview = json.has("preview") && json.get("preview").isJsonObject() ? json.getAsJsonObject("preview") : null;
		if (preview != null) {
			if (preview.has("wear") && preview.get("wear").isJsonObject()) {
				preview.getAsJsonObject("wear").entrySet().forEach(en -> wear.put(en.getKey(), en.getValue().getAsString()));
			}
			if (preview.has("tint") && preview.get("tint").isJsonObject()) {
				preview.getAsJsonObject("tint").entrySet().forEach(en -> tint.put(en.getKey(), en.getValue().getAsInt()));
			}
		}
	}

	/** Picks up the guide scenes: each update animates their parts from where they are drawn now. */
	private void readStages() {
		java.util.Set<String> seen = new java.util.HashSet<>();
		for (JsonElement e : array(json, "panels")) {
			if (e.isJsonObject() && e.getAsJsonObject().has("node") && e.getAsJsonObject().get("node").isJsonObject()) {
				collectStages(e.getAsJsonObject().getAsJsonObject("node"), seen);
			}
		}
		stages.keySet().retainAll(seen);
		if (turning != null && !stages.containsKey(turning)) turning = null;
	}

	private void collectStages(JsonObject node, java.util.Set<String> seen) {
		if ("stage".equals(UiTree.str(node, "t", "")) && UiTree.str(node, "id", null) != null) {
			String sid = UiTree.str(node, "id", null);
			seen.add(sid);
			stages.computeIfAbsent(sid, k -> new UiStage()).update(node);
		}
		JsonElement c = node.get("children");
		if (c != null && c.isJsonArray()) {
			for (JsonElement e : c.getAsJsonArray()) {
				if (e.isJsonObject()) collectStages(e.getAsJsonObject(), seen);
			}
		}
	}

	/** Picks up the text fields: new ones, and ones the server gave another value. */
	private void readFields() {
		Map<String, UiField> seen = new HashMap<>();
		Map<String, UiSlider> seenSliders = new HashMap<>();
		Map<String, UiCheck> seenChecks = new HashMap<>();
		for (Panel p : panels) collectFields(p.node(), seen, seenSliders, seenChecks);
		checks.keySet().retainAll(seenChecks.keySet());
		for (Map.Entry<String, UiCheck> e : seenChecks.entrySet()) {
			UiCheck was = checks.get(e.getKey());
			// What the player set stays until the server says something else.
			if (was == null || was.server != e.getValue().server) checks.put(e.getKey(), e.getValue());
		}
		sliders.keySet().retainAll(seenSliders.keySet());
		for (Map.Entry<String, UiSlider> e : seenSliders.entrySet()) {
			UiSlider now = e.getValue();
			UiSlider was = sliders.get(e.getKey());
			// Being dragged, it stays under the mouse whatever the server says.
			if (was == null || (!e.getKey().equals(sliding) && (was.server != now.server || was.min != now.min || was.max != now.max || was.step != now.step))) {
				sliders.put(e.getKey(), now);
			}
		}
		if (sliding != null && !sliders.containsKey(sliding)) sliding = null;
		Map<String, UiRange> seenRanges = new HashMap<>();
		for (Panel p : panels) collectRanges(p.node(), seenRanges);
		ranges.keySet().retainAll(seenRanges.keySet());
		for (Map.Entry<String, UiRange> e : seenRanges.entrySet()) {
			UiRange now = e.getValue();
			UiRange was = ranges.get(e.getKey());
			// Being dragged, it stays under the mouse; else what the player picked stays until the server says something else.
			if (was == null || (!e.getKey().equals(ranging) && (was.serverFrom != now.serverFrom || was.serverTo != now.serverTo
					|| was.start != now.start || was.end != now.end))) {
				ranges.put(e.getKey(), now);
			}
		}
		if (ranging != null && !ranges.containsKey(ranging)) ranging = null;
		java.util.Set<String> hadFields = new java.util.HashSet<>(fields.keySet());
		fields.keySet().retainAll(seen.keySet());
		for (Map.Entry<String, UiField> e : seen.entrySet()) {
			UiField now = e.getValue();
			UiField was = fields.get(e.getKey());
			if (was == null || !was.server.equals(now.server)) fields.put(e.getKey(), now);
			else was.max = now.max;
		}
		if (focused != null && !fields.containsKey(focused)) focused = null;
		// A "focus" field takes the keyboard when the window opens, and when an update brings it in
		// (the item shop's «В подарок» shows the nickname field; client 1.67.0).
		for (Panel p : panels) {
			Node f = firstFocus(p.node());
			if (f != null && focused == null && (firstRead || !hadFields.contains(f.id))) focused = f.id;
		}
		firstRead = false;
	}

	private static void collectFields(Node n, Map<String, UiField> out, Map<String, UiSlider> outSliders, Map<String, UiCheck> outChecks) {
		if (n.type.equals("check") && n.id != null) {
			outChecks.put(n.id, new UiCheck(n.flag("value")));
		}
		if (n.type.equals("input") && n.id != null) {
			out.put(n.id, new UiField(n.str("value", ""), n.num("max", 32), "digits".equals(n.str("chars")), n.num("rows", 1) > 1));
		}
		if (n.type.equals("slider") && n.id != null) {
			outSliders.put(n.id, new UiSlider(dbl(n, "min", 0), dbl(n, "max", 1), dbl(n, "step", 0), dbl(n, "value", dbl(n, "min", 0))));
		}
		for (Node c : n.children) collectFields(c, out, outSliders, outChecks);
	}

	private static void collectRanges(Node n, Map<String, UiRange> out) {
		if (n.type.equals("timeline") && n.id != null) {
			long end = (long) dbl(n, "end", 0);
			long start = (long) dbl(n, "start", end - 6 * 3600);
			out.put(n.id, new UiRange(start, end, (long) dbl(n, "from", end - 600), (long) dbl(n, "to", end),
					(long) dbl(n, "min", 300), (long) dbl(n, "click", 1200)));
		}
		for (Node c : n.children) collectRanges(c, out);
	}

	private static double dbl(Node n, String key, double fallback) {
		JsonElement e = n.json.get(key);
		return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isNumber() ? e.getAsDouble() : fallback;
	}

	private static Node firstFocus(Node n) {
		if (n.type.equals("input") && n.id != null && n.flag("focus") && !n.flag("disabled")) return n;
		for (Node c : n.children) {
			Node f = firstFocus(c);
			if (f != null) return f;
		}
		return null;
	}

	private static JsonArray array(JsonObject o, String key) {
		return o.has(key) && o.get(key).isJsonArray() ? o.getAsJsonArray(key) : new JsonArray();
	}

	// ------------------------------------------------------------------ Fitting

	@Override
	public boolean fittingScene() {
		return "fitting".equals(scene) && minecraft != null && minecraft.player != null;
	}

	@Override
	public boolean petFocus() {
		return "pet".equals(focus);
	}

	@Override
	public double frameLift() {
		return "low".equals(frame) ? 0.5 : 0;
	}

	@Override
	public Map<String, String> trying() {
		return wear;
	}

	@Override
	public float petYaw() {
		return petYaw;
	}

	@Override
	public float previewYaw() {
		return previewYaw;
	}

	@Override
	public Integer tint(String id) {
		return tint.get(id);
	}

	// ------------------------------------------------------------------ lifecycle

	@Override
	public void added() {
		super.added();
		confirmingLink = false;
		if (UiNet.away == this) UiNet.away = null;
		if (fittingScene()) {
			hudWasHidden = minecraft.gui.hud.isHidden();
			if (!hudWasHidden) minecraft.gui.hud.toggle();
		}
	}

	@Override
	public void removed() {
		if (!confirmingLink && !closedByServer) {
			JsonObject msg = new JsonObject();
			msg.addProperty("window", id);
			msg.addProperty("closed", true);
			UiNet.send(msg);
		}
		if (hudWasHidden != null && !hudWasHidden && minecraft.gui.hud.isHidden()) minecraft.gui.hud.toggle();
		hudWasHidden = null;
		if (textInput) {
			textInput = false;
			minecraft.onTextInputFocusChange(this, false);
		}
		super.removed();
	}

	void closeByServer() {
		closedByServer = true;
		onClose();
	}

	/**
	 * Another screen (a video from the server) covers this window for a while and then puts it
	 * back: the server is not told it closed, and its updates still reach it meanwhile.
	 */
	public void stepAway() {
		confirmingLink = true;
		UiNet.away = this;
	}

	/** The server closed the window while it was away: coming back would show a dead window. */
	public boolean closedWhileAway() {
		return closedByServer;
	}

	void closedAway() {
		closedByServer = true;
		if (UiNet.away == this) UiNet.away = null;
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
		if ("dim".equals(scene)) super.extractBackground(g, mouseX, mouseY, a);
		else if (wheel != null) g.fill(0, 0, width, height, 0x50000000);
	}

	// ------------------------------------------------------------------ layout

	private UiTree tree(boolean tall) {
		Font f = font;
		return new UiTree(new UiTree.Measure() {
			@Override
			public int width(String text, boolean bold) {
				return f.width(styled(text, bold));
			}

			@Override
			public List<String> wrap(String text, boolean bold, int width) {
				List<String> out = new ArrayList<>();
				for (var line : f.getSplitter().splitLines(styled(text, bold), width, net.minecraft.network.chat.Style.EMPTY)) {
					out.add(line.getString());
				}
				return out.isEmpty() ? List.of("") : out;
			}
		}, tall);
	}

	/** Whether the layout being placed is the tall one (the compact one is tried when it does not fit). */
	private boolean placingTall = true;

	private UiTree layout(float partial) {
		UiTree tree = tree(true);
		placingTall = true;
		if (!place(tree, partial)) {
			tree = tree(false);
			placingTall = false;
			place(tree, partial);
		}
		return tree;
	}

	/** Lays the panels out and places them; false if one doesn't fit the screen's height. */
	private boolean place(UiTree tree, float partial) {
		int[] center = {width / 2, height / 2};
		int[] left = null;
		int[] right = null;
		markerXY = new int[markers.size() * 2];
		if (fittingScene()) {
			Vec3 feet = minecraft.player.getPosition(partial);
			Camera cam = minecraft.gameRenderer.mainCamera();
			Vector3fc l = cam.leftVector();
			Vec3 side = new Vec3(l.x(), 0, l.z()).normalize();
			left = project(feet.add(0, 1.05, 0).add(side.scale(1.15)));
			right = project(feet.add(0, 1.05, 0).subtract(side.scale(1.15)));
			for (int i = 0; i < markers.size(); i++) {
				int[] p;
				if (markers.get(i).at().equals("pet")) {
					// Over the fitting pet; off screen (not drawn, not clickable) while there is none.
					Vec3 pet = pro.minehouse.menu.wardrobe.WardrobeCamera.petPoint(partial);
					p = pet == null ? null : project(pet);
					if (p == null) p = new int[] {-1000, -1000};
				} else {
					p = project(markerPoint(markers.get(i).at(), feet, cam, side));
					if (p == null) p = new int[] {center[0], center[1] - 40};
				}
				markerXY[i * 2] = p[0];
				markerXY[i * 2 + 1] = p[1];
			}
		}
		scrollRoots.clear();
		boolean fits = true;
		int bottom = hints.isEmpty() ? EDGE : 40;
		int stackLeft = EDGE;
		int stackRight = EDGE;
		int centerW = 0;
		for (Panel p : panels) {
			if (p.at().equals("center")) centerW += Math.min(p.width(), width - EDGE * 2) + (centerW > 0 ? EDGE : 0);
		}
		// On a narrow screen (big GUI scale) the panels start at the edge, not off it.
		int cx = Math.max(EDGE, center[0] - centerW / 2);
		// The rail hangs under the top panels (the wardrobe's search row made top_left taller, Тимур 01.12).
		railTop = RAIL_TOP;
		for (Panel p : panels) {
			if (p.at().equals("top_left") || p.at().equals("top") || p.at().equals("top_right")) {
				int h = tree.layout(p.node(), 0, 0, Math.min(p.width(), width - EDGE * 2));
				railTop = Math.max(railTop, EDGE + h + RAIL_GAP);
			}
		}
		for (Panel p : panels) {
			if (p.at().equals("rail")) {
				placeRail(tree, p);
				continue;
			}
			int w = Math.min(p.width(), width - EDGE * 2);
			int h = tree.layout(p.node(), 0, 0, w);
			if (h > height - bottom - EDGE) fits = false;
			int x;
			int y;
			switch (p.at()) {
				case "player_left" -> {
					x = left == null ? center[0] - 70 - w : left[0] - w;
					x = Mth.clamp(x, EDGE, Math.max(EDGE, center[0] - 46 - w));
					y = Mth.clamp((left == null ? center[1] : left[1]) - h / 2, EDGE, Math.max(EDGE, height - bottom - h));
					y = belowRail(x, w, y, h, bottom);
				}
				case "player_right" -> {
					x = right == null ? center[0] + 70 : right[0];
					x = Mth.clamp(x, Math.min(width - EDGE - w, center[0] + 46), width - EDGE - w);
					y = Mth.clamp((right == null ? center[1] : right[1]) - h / 2 + 12, EDGE, Math.max(EDGE, height - bottom - h));
					y = belowRail(x, w, y, h, bottom);
				}
				case "left" -> {
					x = EDGE;
					y = stackLeft;
					stackLeft += h + EDGE;
				}
				case "right" -> {
					x = width - EDGE - w;
					y = stackRight;
					stackRight += h + EDGE;
				}
				case "top" -> {
					x = center[0] - w / 2;
					y = EDGE;
				}
				case "bottom" -> {
					x = center[0] - w / 2;
					// Beside a bottom_left column, not over it (the wardrobe's sections and its bar).
					int beside = bottomLeftWidth();
					if (beside > 0) x = Math.min(Math.max(x, EDGE + beside + EDGE), width - EDGE - w);
					y = height - bottom - h;
				}
				case "bottom_left" -> {
					x = EDGE;
					y = height - bottom - h;
				}
				case "top_left" -> {
					x = EDGE;
					y = EDGE;
				}
				case "top_right" -> {
					x = width - EDGE - w;
					y = EDGE;
				}
				default -> {
					x = cx;
					cx += w + EDGE;
					y = Math.max(EDGE, (height - bottom - h) / 2);
				}
			}
			UiTree.shift(p.node(), x, y);
			int avail = height - bottom - EDGE;
			if (h > avail && avail >= 80) {
				Node root = p.node();
				int index = panels.indexOf(p);
				double[] saved = panelScroll.get(index);
				int slot = placingTall ? 1 : 2;
				// A different height is a different page of the window: start at the top again.
				double at = saved != null && saved[slot] == h ? saved[0] : 0;
				double max = h - avail;
				at = Mth.clamp(at, 0, max);
				if (saved == null) saved = new double[] {0, -1, -1};
				saved[slot] = h;
				if (saved[0] != at && saved[slot] == h) saved[0] = at;
				panelScroll.put(index, saved);
				root.h = avail;
				for (Node c : root.children) UiTree.shift(c, 0, -(int) at);
				scrollRoots.put(root, new double[] {max, at, index});
			}
		}
		// Grids: scroll (clamped) and remember which nodes they are.
		grids.clear();
		for (Panel p : panels) scrollGrids(p.node());
		return fits;
	}

	// ------------------------------------------------------------------ the hanger rail

	private static final int RAIL_TOP = 30;
	/** Between the bottom of the top panels and the rail's highest point. */
	private static final int RAIL_GAP = 8;
	private int railTop = RAIL_TOP;
	private static final int RAIL_SAG = 16;
	private static final int RAIL_HANG = 10;

	/** The rail's height (GUI y) at x: an arc, highest in the middle. */
	private int railY(double x) {
		double t = (x - width / 2.0) / (width / 2.0);
		return (int) Math.round(railTop + RAIL_SAG * t * t);
	}

	private static int railSelected(Node row) {
		for (int i = 0; i < row.children.size(); i++) {
			if (row.children.get(i).flag("selected")) return i;
		}
		return 0;
	}

	/**
	 * The cards of a panel at "rail" (its node's children) hang on the arc, the picked one in the
	 * middle; the others off to the sides, gently swaying. The panel's node covers the strip so
	 * clicks there reach the cards and don't turn the player.
	 */
	private void placeRail(UiTree tree, Panel p) {
		Node row = p.node();
		int n = row.children.size();
		int cw = Math.min(p.width(), Math.max(40, width / 6));
		int step = cw + 6;
		int sel = railSelected(row);
		long now = System.nanoTime();
		if (Float.isNaN(railPos) || Math.abs(railPos - sel) > n) railPos = sel;
		float dt = Math.min(0.1f, Math.max(0, (now - railNanos) / 1e9f));
		railNanos = now;
		railPos += (sel - railPos) * Math.min(1, dt * 12);
		double time = now / 1e9;
		int bottom = railTop + RAIL_SAG;
		for (int i = 0; i < n; i++) {
			Node c = row.children.get(i);
			int h = tree.layout(c, 0, 0, cw);
			double center = width / 2.0 + (i - railPos) * step;
			if (center + cw / 2.0 < 0 || center - cw / 2.0 > width) {
				UiTree.shift(c, -10000, -10000);
				continue;
			}
			int sway = (int) Math.round(Math.sin(time * 1.7 + i * 0.9) * (i == sel ? 0.6 : 1.2));
			int top = railY(center) + RAIL_HANG + sway;
			UiTree.shift(c, (int) Math.round(center - cw / 2.0), top);
			bottom = Math.max(bottom, top + h);
		}
		row.x = 0;
		row.y = 0;
		row.w = width;
		row.h = bottom + 2;
	}

	/** A panel beside the player goes under the cards hanging above it (if it still fits above the hints). */
	private int belowRail(int x, int w, int y, int h, int bottom) {
		Panel rail = railPanel();
		if (rail == null) return y;
		int under = 0;
		for (Node c : rail.node().children) {
			if (c.x < -1000 || c.x + c.w <= x || c.x >= x + w) continue;
			under = Math.max(under, c.y + c.h + 4);
		}
		return Math.max(y, Math.min(under, height - bottom - h));
	}

	private int bottomLeftWidth() {
		for (Panel p : panels) {
			if (p.at().equals("bottom_left")) return Math.min(p.width(), width - EDGE * 2);
		}
		return 0;
	}

	private Panel railPanel() {
		for (Panel p : panels) {
			if (p.at().equals("rail")) return p;
		}
		return null;
	}

	/** The arc, and a hook and a string from it to every card hanging there. */
	private void drawRail(GuiGraphicsExtractor g, Panel p, int mx, int my, float time) {
		int rail = 0xFFD4D4D8;
		for (int x = 0; x < width; x++) {
			int y = railY(x + 0.5);
			g.fill(x, y, x + 1, y + 2, rail);
		}
		g.fill(2, railY(2) - 2, 6, railY(2) + 4, rail);
		g.fill(width - 6, railY(width - 2) - 2, width - 2, railY(width - 2) + 4, rail);
		for (Node c : p.node().children) {
			if (c.x < -1000) continue;
			int cx = c.x + c.w / 2;
			int y = railY(cx);
			int hook = c.flag("selected") ? Theme.ACCENT : rail;
			g.fill(cx - 3, y - 4, cx + 3, y - 3, hook);
			g.fill(cx + 2, y - 3, cx + 3, y, hook);
			g.fill(cx - 3, y - 3, cx - 2, y - 1, hook);
			g.fill(cx, y, cx + 1, c.y, hook);
		}
		for (Node c : p.node().children) {
			if (c.x < -1000) continue;
			draw(g, c, mx, my, time, false, null);
		}
	}

	/** A, D, the arrows and the wheel step along the rail: the neighbour card's click. */
	private boolean stepRail(int d) {
		Panel p = railPanel();
		if (p == null || p.node().children.isEmpty()) return false;
		List<Node> cards = p.node().children;
		int i = Mth.clamp(railSelected(p.node()) + d, 0, cards.size() - 1);
		JsonObject click = cards.get(i).click();
		if (click != null && !cards.get(i).flag("selected")) {
			minecraft.getSoundManager().play(net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(
					net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK.value(), 1.8F, 0.15F));
			send(click);
		}
		return true;
	}

	private void scrollGrids(Node n) {
		if (n.type.equals("grid")) {
			double s = Mth.clamp(scrolls.getOrDefault(key(n), 0.0), 0, n.maxScroll);
			scrolls.put(key(n), s);
			grids.put(n, (int) s);
			for (Node c : n.children) UiTree.shift(c, 0, -(int) s);
		}
		for (Node c : n.children) scrollGrids(c);
	}

	private static String key(Node n) {
		return n.id != null ? n.id : "";
	}

	private static Vec3 markerPoint(String at, Vec3 feet, Camera cam, Vec3 side) {
		if (at.equals("back")) {
			// Facing the camera, the back is behind the body: its dot goes to the shoulder.
			Minecraft mc = Minecraft.getInstance();
			UiScreen screen = mc.gui.screen() instanceof UiScreen s ? s : null;
			double bodyYaw = Math.toRadians(mc.player.getYRot() + (screen == null ? 0 : screen.previewYaw));
			Vec3 front = new Vec3(-Math.sin(bodyYaw), 0, Math.cos(bodyYaw));
			Vec3 toCam = cam.position().subtract(feet);
			if (front.dot(new Vec3(toCam.x, 0, toCam.z).normalize()) > 0.3) {
				return feet.add(0, 1.3, 0).subtract(front.scale(0.2)).subtract(side.scale(0.42));
			}
			return feet.add(0, 1.12, 0).subtract(front.scale(0.28));
		}
		if (at.equals("feet")) return feet.add(0, 0.1, 0);
		// Client 1.54.0+ (Cosmetics sends these only to clients with the pet_focus channel):
		// on the body's surface facing the camera, so the dot never hides behind you.
		Vec3 toCam = cam.position().subtract(feet);
		Vec3 out = new Vec3(toCam.x, 0, toCam.z).normalize();
		if (at.equals("body")) return feet.add(0, 1.08, 0).add(out.scale(0.2));
		if (at.equals("belt")) return feet.add(0, 0.76, 0).add(out.scale(0.22));
		if (at.equals("shoulder")) return feet.add(0, 1.48, 0).add(side.scale(0.32)).add(out.scale(0.05));
		return feet.add(0, 1.78, 0);
	}

	/** Where a world point is on the screen (GUI pixels), or null if it is behind the camera. */
	private int[] project(Vec3 p) {
		Camera cam = minecraft.gameRenderer.mainCamera();
		Vec3 v = p.subtract(cam.position());
		Vector3fc f = cam.forwardVector();
		Vector3fc u = cam.upVector();
		Vector3fc l = cam.leftVector();
		double z = v.x * f.x() + v.y * f.y() + v.z * f.z();
		if (z < 0.05) return null;
		double x = -(v.x * l.x() + v.y * l.y() + v.z * l.z());
		double y = v.x * u.x() + v.y * u.y() + v.z * u.z();
		double k = (height / 2.0) / Math.tan(Math.toRadians(cam.getFov()) / 2);
		return new int[] {(int) Math.round(width / 2.0 + x / z * k), (int) Math.round(height / 2.0 - y / z * k)};
	}

	// ------------------------------------------------------------------ drawing

	private UiTree current;

	@Override
	public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
		syncTextInput();
		super.extractRenderState(g, mouseX, mouseY, a);
		if (wheel != null) {
			drawWheel(g, mouseX, mouseY);
			return;
		}
		current = layout(a);
		if (fittingScene()) drawMarkers(g, mouseX, mouseY);
		float time = (minecraft.level != null ? minecraft.level.getGameTime() : System.currentTimeMillis() / 50f) + a;
		for (Panel p : panels) {
			Node n = p.node();
			if (p.at().equals("rail")) {
				drawRail(g, p, mouseX, mouseY, time);
				continue;
			}
			card(g, n.x, n.y, n.x + n.w, n.y + n.h, color(n, "bg", Theme.CARD), color(n, "border", Theme.BORDER));
			double[] sc = scrollRoots.get(n);
			if (sc != null) g.enableScissor(n.x + 1, n.y + 1, n.x + n.w - 1, n.y + n.h - 1);
			draw(g, n, mouseX, mouseY, time, false, null);
			if (sc != null) {
				g.disableScissor();
				// A thin bar on the right edge: how far down the window is read.
				int trackH = n.h - 8;
				int thumb = Math.max(14, (int) (trackH * (double) n.h / (n.h + sc[0])));
				int ty = n.y + 4 + (int) ((trackH - thumb) * (sc[1] / sc[0]));
				g.fill(n.x + n.w - 4, n.y + 4, n.x + n.w - 2, n.y + 4 + trackH, 0x40FFFFFF);
				g.fill(n.x + n.w - 4, ty, n.x + n.w - 2, ty + thumb, 0xB0FFFFFF);
			}
		}
		drawHints(g);
		drawSuggest(g, mouseX, mouseY);
		Node tip = suggestBox != null ? null : find(mouseX, mouseY, n -> tooltip(n) != null);
		if (tip != null) {
			// lines break at \n: one literal with a newline shows as a square glyph
			java.util.List<Component> lines = new java.util.ArrayList<>();
			for (String line : tooltip(tip).split("\n")) {
				lines.add(Component.literal(line));
			}
			g.setComponentTooltipForNextFrame(font, lines, mouseX, mouseY);
		}
	}

	/** The list under the focused field: matches of what is typed, the picked one lit. */
	private void drawSuggest(GuiGraphicsExtractor g, int mx, int my) {
		suggestShown = List.of();
		suggestBox = null;
		if (focused == null || wheel != null) return;
		Node n = focusedNode();
		UiField f = fields.get(focused);
		if (n == null || f == null || f.multiline) return;
		JsonElement e = n.json.get("suggest");
		if (e == null || !e.isJsonArray()) return;
		JsonArray arr = e.getAsJsonArray();
		if (arr != suggestSrc) {
			suggestSrc = arr;
			List<String> all = new ArrayList<>();
			for (JsonElement x : arr) {
				if (x.isJsonPrimitive()) all.add(x.getAsString());
			}
			suggestAll = all;
		}
		if (!focused.equals(suggestFor) || !f.text.equals(suggestText)) {
			suggestPick = 0;
			suggestFor = focused;
			suggestText = f.text;
		}
		if (f.text.equals(suggestTaken)) return;
		List<String> m = UiSuggest.match(suggestAll, f.text, 6);
		if (m.isEmpty()) return;
		if (suggestPick >= m.size()) suggestPick = 0;
		int x = n.x;
		int y = n.y + n.h + 1;
		int w = n.w;
		int h = m.size() * SUGGEST_ROW + 2;
		suggestShown = m;
		suggestBox = new int[] {x, y, w, h};
		card(g, x, y, x + w, y + h, 0xFF09090B, Theme.BORDER);
		for (int i = 0; i < m.size(); i++) {
			int ry = y + 1 + i * SUGGEST_ROW;
			boolean over = mx >= x && mx < x + w && my >= ry && my < ry + SUGGEST_ROW;
			if (i == suggestPick || over) g.fill(x + 1, ry, x + w - 1, ry + SUGGEST_ROW, i == suggestPick ? 0xFF3F3F46 : Theme.HOVER_BG);
			Component c = Component.literal(font.plainSubstrByWidth(m.get(i), w - 10));
			g.text(font, c, x + 5, ry + 2, i == suggestPick ? Theme.FG : Theme.MUTED, false);
		}
	}

	private void takeSuggest(String s) {
		UiField f = focused == null ? null : fields.get(focused);
		if (f == null) return;
		f.clear();
		f.insert(s);
		suggestTaken = f.text;
		suggestShown = List.of();
		suggestBox = null;
	}

	/** A node's tooltip; a tab shown as an icon only gets its name. */
	private String tooltip(Node n) {
		String tip = n.str("tooltip");
		if (tip != null || !n.type.equals("tab")) return tip;
		return n.flag("active") && labelledTab(n) ? null : n.str("text");
	}

	private boolean labelledTab(Node tab) {
		for (Panel p : panels) {
			Node tabs = parentOf(p.node(), tab);
			if (tabs != null) return current.labelled(tabs, tab);
		}
		return false;
	}

	private static Node parentOf(Node n, Node child) {
		for (Node c : n.children) {
			if (c == child) return n;
			Node found = parentOf(c, child);
			if (found != null) return found;
		}
		return null;
	}

	private int color(Node n, String key, int fallback) {
		return UiTree.color(n.str(key), fallback);
	}

	/** @param hot the card around is hovered or selected (models turn) */
	private void draw(GuiGraphicsExtractor g, Node n, int mx, int my, float time, boolean hot, int[] clip) {
		boolean hover = n.over(mx, my) && (clip == null || inside(clip, mx, my));
		switch (n.type) {
			case "card" -> {
				boolean clickable = n.click() != null;
				int bg = color(n, "bg", Theme.MUTED_BG);
				if (clickable && hover) bg = Theme.HOVER_BG;
				int border = n.flag("selected") ? Theme.ACCENT : color(n, "border", Theme.BORDER);
				card(g, n.x, n.y, n.x + n.w, n.y + n.h, bg, border);
				hot = hot || hover || n.flag("selected");
			}
			case "col", "row" -> {
				if (n.str("bg") != null || n.str("border") != null) {
					card(g, n.x, n.y, n.x + n.w, n.y + n.h, color(n, "bg", 0), color(n, "border", 0));
				}
			}
			case "text" -> text(g, n);
			case "button" -> button(g, n, hover);
			case "input" -> input(g, n, hover);
			case "slider" -> slider(g, n, hover);
			case "timeline" -> timeline(g, n, mx, my, hover);
			case "check" -> check(g, n, hover);
			case "tabs" -> {
				tabs(g, n, mx, my);
				return; // the tabs draw their icons themselves
			}
			case "grid" -> {
				int[] c = {n.x - 1, n.y - 1, n.x + n.w + 1, n.y + n.h};
				g.enableScissor(c[0], c[1], c[2], c[3]);
				if (n.children.isEmpty() && n.str("empty") != null) {
					int y = n.y + Math.max(0, Math.min(30, (n.h - n.lines.size() * UiTree.LINE) / 2));
					for (String line : n.lines) {
						Component e = Component.literal(line);
						g.text(font, e, n.x + (n.w - font.width(e)) / 2, y, Theme.MUTED, false);
						y += UiTree.LINE;
					}
				}
				for (Node child : n.children) {
					if (child.y > n.y + n.h || child.y + child.h < n.y) continue;
					draw(g, child, mx, my, time, hot, c);
				}
				g.disableScissor();
				if (n.maxScroll > 0) scrollbar(g, n, mx, my);
				return;
			}
			case "item" -> {
				ItemStack stack = item(n.str("item", "minecraft:barrier"), n.str("model"));
				g.item(stack, n.x + (n.w - 16) / 2, n.y + (n.h - 16) / 2);
			}
			case "model" -> model(g, n, hot, time);
			case "explainer" -> explainer(g, n);
			case "stage" -> stage(g, n);
			case "swatch" -> swatch(g, n, hover);
			case "divider" -> g.fill(n.x, n.y, n.x + n.w, n.y + 1, color(n, "color", Theme.BORDER));
			case "image" -> {
				String tex = n.str("texture");
				Identifier texture = tex == null ? null : Identifier.tryParse(tex);
				if (texture != null) g.blit(RenderPipelines.GUI_TEXTURED, texture, n.x, n.y, 0, 0, n.w, n.h, n.w, n.h, n.w, n.h, 0xFFFFFFFF);
			}
			default -> {
			}
		}
		for (Node c : n.children) draw(g, c, mx, my, time, hot, clip);
	}

	/** Track of a scrolling grid: just right of it, in the panel's padding. */
	private static int[] track(Node grid) {
		int x = grid.x + grid.w + 3;
		return new int[] {x, grid.y, x + 3, grid.y + grid.h};
	}

	/** The thumb's top and bottom on the track. */
	private int[] thumb(Node grid) {
		int[] t = track(grid);
		int h = t[3] - t[1];
		int th = Math.max(12, h * h / (h + grid.maxScroll));
		double s = scrolls.getOrDefault(key(grid), 0.0) / grid.maxScroll;
		int y = t[1] + (int) Math.round((h - th) * s);
		return new int[] {y, y + th};
	}

	/** Shows that the list goes on: a track with a thumb, which can be dragged. */
	private void scrollbar(GuiGraphicsExtractor g, Node grid, int mx, int my) {
		int[] t = track(grid);
		int[] th = thumb(grid);
		boolean hot = (scrollDrag != null && key(scrollDrag).equals(key(grid))) || (mx >= t[0] - 2 && mx < t[2] + 2 && my >= t[1] && my < t[3]);
		g.fill(t[0], t[1] + 1, t[2], t[3] - 1, Theme.BORDER);
		g.fill(t[0], th[0] + 1, t[2], th[1] - 1, hot ? Theme.FG : Theme.FAINT);
		g.fill(t[0] + 1, th[0], t[2] - 1, th[1], hot ? Theme.FG : Theme.FAINT);
	}

	private Node scrollDrag;
	private double scrollDragOffset;

	private Node trackAt(double mx, double my) {
		for (Node grid : grids.keySet()) {
			if (grid.maxScroll <= 0) continue;
			int[] t = track(grid);
			if (mx >= t[0] - 2 && mx < t[2] + 2 && my >= t[1] && my < t[3]) return grid;
		}
		return null;
	}

	private void dragScroll(Node grid, double my) {
		int[] t = track(grid);
		int[] th = thumb(grid);
		int room = (t[3] - t[1]) - (th[1] - th[0]);
		if (room <= 0) return;
		double s = (my - scrollDragOffset - t[1]) / room;
		scrolls.put(key(grid), Mth.clamp(s, 0, 1) * grid.maxScroll);
	}

	private static boolean inside(int[] clip, double mx, double my) {
		return mx >= clip[0] && mx < clip[2] && my >= clip[1] && my < clip[3];
	}

	private static MutableComponent styled(String s, boolean bold) {
		MutableComponent c = Component.literal(s);
		return bold ? c.withStyle(st -> st.withBold(true)) : c;
	}

	private void text(GuiGraphicsExtractor g, Node n) {
		boolean bold = n.flag("bold");
		int color = color(n, "color", Theme.FG);
		String align = n.str("align", "left");
		int y = n.y;
		boolean strike = n.flag("strike");
		for (String line : n.lines) {
			MutableComponent c = styled(line, bold);
			// An old price, crossed out (item shop, client 1.67.0).
			if (strike) c = c.withStyle(st -> st.withStrikethrough(true));
			int w = font.width(c) + (n.coin() ? UiTree.COIN_GAP + UiTree.COIN : 0);
			int x = align.equals("center") ? n.x + (n.w - w) / 2 : align.equals("right") ? n.x + n.w - w : n.x;
			g.text(font, c, x, y, color, false);
			if (n.coin()) coin(g, x + font.width(c) + UiTree.COIN_GAP, y - 1, n.enderCoin());
			y += UiTree.LINE;
		}
	}

	private void button(GuiGraphicsExtractor g, Node n, boolean hover) {
		String style = n.str("style", "primary");
		boolean on = !n.flag("disabled");
		hover = hover && on;
		Component label = Component.literal(n.str("text", ""));
		int fg;
		switch (style) {
			case "danger" -> {
				card(g, n.x, n.y, n.x + n.w, n.y + n.h, hover ? 0x33F87171 : 0, on ? Theme.RED : Theme.DISABLED);
				fg = on ? Theme.RED : Theme.DISABLED;
			}
			case "outline" -> {
				card(g, n.x, n.y, n.x + n.w, n.y + n.h, hover ? Theme.HOVER_BG : 0, Theme.BORDER);
				fg = on ? Theme.FG : Theme.DISABLED;
			}
			case "ghost" -> {
				if (hover) card(g, n.x, n.y, n.x + n.w, n.y + n.h, Theme.HOVER_BG, 0);
				fg = on ? Theme.FG : Theme.DISABLED;
			}
			case "link" -> fg = !on ? Theme.DISABLED : hover ? Theme.FG : Theme.ACCENT;
			default -> {
				card(g, n.x, n.y, n.x + n.w, n.y + n.h, on ? (hover ? Theme.PRIMARY_HOVER : Theme.PRIMARY) : 0xFF27272A, 0);
				fg = on ? Theme.ON_PRIMARY : Theme.DISABLED;
			}
		}
		fg = color(n, "color", fg);
		int w = font.width(label) + (n.coin() ? UiTree.COIN_GAP + UiTree.COIN : 0);
		int x = style.equals("link") ? n.x + n.w - w - 2 : n.x + (n.w - w) / 2;
		int y = n.y + (n.h - 8) / 2;
		g.text(font, label, x, y, fg, false);
		if (n.coin()) coin(g, x + font.width(label) + UiTree.COIN_GAP, y - 1, n.enderCoin());
	}

	/** A text field: a dark box, the text (or the grey placeholder) and a blinking caret while it has the keyboard. */
	private void input(GuiGraphicsExtractor g, Node n, boolean hover) {
		UiField f = n.id == null ? null : fields.get(n.id);
		boolean on = f != null && !n.flag("disabled");
		boolean focus = on && n.id.equals(focused);
		card(g, n.x, n.y, n.x + n.w, n.y + n.h, Theme.MUTED_BG, focus ? Theme.ACCENT : hover && on ? Theme.FAINT : Theme.BORDER);
		// Where the IME (Chinese, Japanese, ...) shows its candidates: under the field.
		if (focus) minecraft.textInputManager().setTextInputArea(n.x, n.y, n.x + n.w, n.y + n.h);
		int x0 = n.x + 5;
		int room = n.w - 10;
		int ty = f != null && f.multiline ? n.y + 4 : n.y + (n.h - 8) / 2;
		if (f == null || f.text.isEmpty()) {
			String ph = n.str("placeholder");
			if (ph != null) {
				String shown = font.plainSubstrByWidth(ph, room);
				g.text(font, Component.literal(shown), x0, ty, Theme.FAINT, false);
			}
			if (focus && caretOn()) g.fill(x0, ty - 1, x0 + 1, ty + 9, Theme.FG);
			return;
		}
		if (f.multiline) {
			inputLines(g, n, f, x0, room, ty, on, focus);
			return;
		}
		// Scroll so the caret stays in the box.
		f.scrollTo(room, s -> font.width(s));
		String shown = font.plainSubstrByWidth(f.text.substring(f.scroll), room);
		g.enableScissor(n.x + 1, n.y + 1, n.x + n.w - 1, n.y + n.h - 1);
		if (focus && f.hasSelection()) {
			int a = Math.max(f.scroll, f.selStart());
			int b = Math.min(f.scroll + shown.length(), f.selEnd());
			if (b > a) {
				int sx0 = x0 + font.width(f.text.substring(f.scroll, a));
				int sx1 = x0 + font.width(f.text.substring(f.scroll, b));
				g.fill(sx0, ty - 1, sx1, ty + 9, SELECTION);
			}
		}
		g.text(font, Component.literal(shown), x0, ty, on ? Theme.FG : Theme.DISABLED, false);
		if (focus && caretOn()) {
			int cx = x0 + font.width(f.text.substring(f.scroll, f.cursor));
			g.fill(cx, ty - 1, cx + 1, ty + 9, Theme.FG);
		}
		g.disableScissor();
	}

	/** A slider: the track filled up to the thumb, "label: value" in the middle. */
	private void slider(GuiGraphicsExtractor g, Node n, boolean hover) {
		UiSlider sl = n.id == null ? null : sliders.get(n.id);
		boolean on = sl != null && !n.flag("disabled");
		boolean active = on && n.id.equals(sliding);
		card(g, n.x, n.y, n.x + n.w, n.y + n.h, Theme.MUTED_BG, active ? Theme.ACCENT : hover && on ? Theme.FAINT : Theme.BORDER);
		if (sl == null) return;
		int x0 = n.x + 3;
		int x1 = n.x + n.w - 3;
		int tx = x0 + (int) Math.round((x1 - x0 - 4) * sl.fraction());
		if (tx > x0) g.fill(x0, n.y + 3, tx + 2, n.y + n.h - 3, on ? (Theme.ACCENT & 0xFFFFFF) | 0x50000000 : 0x3052525B);
		g.fill(tx, n.y + 2, tx + 4, n.y + n.h - 2, !on ? Theme.DISABLED : active || hover ? Theme.FG : 0xFFD4D4D8);
		String label = n.str("label");
		String text = (label == null || label.isEmpty() ? "" : label + ": ") + sl.text() + n.str("unit", "");
		Component c = Component.literal(font.plainSubstrByWidth(text, n.w - 8));
		g.text(font, c, n.x + (n.w - font.width(c)) / 2, n.y + (n.h - 8) / 2, on ? Theme.FG : Theme.DISABLED, true);
	}

	private static final java.time.format.DateTimeFormatter TL_HM = java.time.format.DateTimeFormatter.ofPattern("HH:mm");
	private static final java.time.format.DateTimeFormatter TL_DAY = java.time.format.DateTimeFormatter.ofPattern("dd.MM");
	private static final long[] TL_STEPS = {300, 600, 900, 1800, 3600, 7200, 10800, 21600, 43200, 86400};

	private static String clock(long t, boolean day) {
		return java.time.Instant.ofEpochSecond(t).atZone(java.time.ZoneId.systemDefault()).format(day ? TL_DAY : TL_HM);
	}

	/** Left and right ends of a timeline's track, inside its border. */
	private static int[] timelineSpan(Node n) {
		return new int[] {n.x + 2, n.x + n.w - 2};
	}

	private static int timelineX(Node n, UiRange r, long t) {
		int[] s = timelineSpan(n);
		return s[0] + (int) Math.round((s[1] - s[0]) * r.fraction(t));
	}

	/**
	 * A timeline: the track with hour lines, coloured marks (what happened when), the picked stretch
	 * over them, the times under the track (the player's own clock) and the stretch's times in accent.
	 */
	private void timeline(GuiGraphicsExtractor g, Node n, int mx, int my, boolean hover) {
		UiRange r = n.id == null ? null : ranges.get(n.id);
		boolean on = r != null && !n.flag("disabled");
		int y0 = n.y;
		int y1 = n.y + UiTree.TIMELINE_TRACK;
		boolean overTrack = on && mx >= n.x && mx < n.x + n.w && my >= y0 && my < y1;
		card(g, n.x, y0, n.x + n.w, y1, Theme.MUTED_BG, n.id != null && n.id.equals(ranging) ? Theme.ACCENT : overTrack ? Theme.FAINT : Theme.BORDER);
		if (r == null) return;
		int[] span = timelineSpan(n);
		long len = Math.max(1, r.end - r.start);
		long step = TL_STEPS[TL_STEPS.length - 1];
		for (long st : TL_STEPS) {
			if ((span[1] - span[0]) * (double) st / len >= 34) {
				step = st;
				break;
			}
		}
		long off = java.time.ZoneId.systemDefault().getRules().getOffset(java.time.Instant.ofEpochSecond(r.start)).getTotalSeconds();
		long first = Math.floorDiv(r.start + off + step - 1, step) * step - off;
		g.enableScissor(n.x, n.y, n.x + n.w, n.y + n.h);
		for (long t = first; t <= r.end; t += step) {
			int x = timelineX(n, r, t);
			g.fill(x, y0 + 1, x + 1, y1 - 1, 0xFF27272A);
			Component c = Component.literal(clock(t, step >= 86400));
			int w = font.width(c);
			int lx = Math.max(n.x, Math.min(n.x + n.w - w, x - w / 2));
			g.text(font, c, lx, y1 + 3, Theme.FAINT, false);
		}
		// Marks: a thin bar each, coloured by what it was.
		com.google.gson.JsonElement marks = n.json.get("marks");
		String tip = null;
		int tipCount = 0;
		if (marks != null && marks.isJsonArray()) {
			for (com.google.gson.JsonElement e : marks.getAsJsonArray()) {
				if (!e.isJsonObject()) continue;
				JsonObject m = e.getAsJsonObject();
				long t = m.has("t") ? m.get("t").getAsLong() : 0;
				if (t < r.start || t > r.end) continue;
				int x = timelineX(n, r, t);
				int color = UiTree.color(UiTree.str(m, "c", null), Theme.MUTED);
				g.fill(x, y0 + 4, x + 1, y1 - 4, color);
				if (overTrack && Math.abs(mx - x) <= 2) {
					if (tip == null) tip = UiTree.str(m, "tip", null);
					tipCount++;
				}
			}
		}
		// The picked stretch.
		int sx0 = timelineX(n, r, r.from);
		int sx1 = Math.max(sx0 + 2, timelineX(n, r, r.to));
		int accent = on ? Theme.ACCENT : Theme.DISABLED;
		g.fill(sx0, y0 + 1, sx1, y1 - 1, (accent & 0xFFFFFF) | 0x45000000);
		g.fill(sx0, y0 + 1, sx0 + 1, y1 - 1, accent);
		g.fill(sx1 - 1, y0 + 1, sx1, y1 - 1, accent);
		if (overTrack) {
			int hy = y0 + UiTree.TIMELINE_TRACK / 2 - 3;
			g.fill(sx0 - 1, hy, sx0 + 2, hy + 6, Theme.FG);
			g.fill(sx1 - 2, hy, sx1 + 1, hy + 6, Theme.FG);
		}
		// Its times under it, over the hour labels.
		Component sel = Component.literal(clock(r.from, false) + "–" + clock(r.to, false));
		int sw = font.width(sel);
		int lx = Math.max(n.x, Math.min(n.x + n.w - sw - 4, (sx0 + sx1) / 2 - sw / 2 - 2));
		g.fill(lx, y1 + 1, lx + sw + 4, y1 + 12, Theme.MUTED_BG);
		g.text(font, sel, lx + 2, y1 + 3, accent, false);
		g.disableScissor();
		if (overTrack && ranging == null) {
			String at = clock(r.timeAt((mx - span[0]) / (double) Math.max(1, span[1] - span[0])), false);
			String line = tip == null ? at : tip + (tipCount > 1 ? "  +" + (tipCount - 1) : "");
			g.setTooltipForNextFrame(font, Component.literal(line), mx, my);
		}
	}

	/** The timeline's node in the current layout, by id. */
	private Node timelineNode(String id) {
		for (Panel p : panels) {
			Node n = byType(p.node(), "timeline", id);
			if (n != null) return n;
		}
		return null;
	}

	private double timelineFraction(Node n, double mx) {
		int[] s = timelineSpan(n);
		return (mx - s[0]) / Math.max(1, s[1] - s[0]);
	}

	/** Self-test and the server: the picked stretch of a timeline, "from-to". */
	String rangeText(String id) {
		UiRange r = ranges.get(id);
		return r == null ? null : r.text();
	}

	/** A checkbox (square, tick, text after) or a switch (text, then the iPhone-like switch at the right edge). */
	private void check(GuiGraphicsExtractor g, Node n, boolean hover) {
		UiCheck c = n.id == null ? null : checks.get(n.id);
		boolean on = c != null && !n.flag("disabled");
		float pos = c == null ? (n.flag("value") ? 1 : 0) : c.position(System.currentTimeMillis());
		int textColor = on ? Theme.FG : Theme.DISABLED;
		if ("switch".equals(n.str("style"))) {
			int tw = UiTree.SWITCH_W;
			int th = UiTree.SWITCH_H;
			int sx = n.x + n.w - tw;
			int sy = n.y + (n.h - th) / 2;
			int off = on ? (hover ? 0xFF52525B : 0xFF3F3F46) : 0xFF27272A;
			int lit = on ? 0xFF30D158 : 0xFF1F5E33;
			pill(g, sx, sy, tw, th, lerpColor(off, lit, pos));
			int k = th - 2;
			int kx = sx + 1 + Math.round((tw - 2 - k) * pos);
			pill(g, kx, sy + 1, k, k, on ? 0xFFFAFAFA : 0xFFA1A1AA);
			Component text = Component.literal(font.plainSubstrByWidth(n.str("text", ""), Math.max(0, n.w - tw - 8)));
			g.text(font, text, n.x, n.y + (n.h - 8) / 2, textColor, false);
			return;
		}
		int b = UiTree.BOX;
		int bx = n.x;
		int by = n.y + (n.h - b) / 2;
		int border = !on ? Theme.BORDER : pos > 0.5f ? Theme.ACCENT : hover ? Theme.FAINT : 0xFF3F3F46;
		card(g, bx, by, bx + b, by + b, lerpColor(Theme.MUTED_BG, on ? Theme.ACCENT : Theme.DISABLED, pos), border);
		if (pos > 0.05f) tick(g, bx, by, ((int) (pos * 255) << 24) | (on ? 0x18181B : 0x27272A));
		Component text = Component.literal(font.plainSubstrByWidth(n.str("text", ""), Math.max(0, n.w - b - 5)));
		g.text(font, text, bx + b + 5, n.y + (n.h - 8) / 2, textColor, false);
	}

	/** The tick in a 10x10 checkbox, 2 px thick. */
	private static void tick(GuiGraphicsExtractor g, int x, int y, int color) {
		int[][] px = {{2, 4}, {3, 5}, {4, 6}, {5, 5}, {6, 4}, {7, 3}, {8, 2}};
		for (int[] p : px) g.fill(x + p[0], y + p[1], x + p[0] + 1, y + p[1] + 2, color);
	}

	/** A rounded bar with round ends (a circle when w == h), drawn row by row. */
	private static void pill(GuiGraphicsExtractor g, int x, int y, int w, int h, int color) {
		float r = h / 2f;
		for (int i = 0; i < h; i++) {
			float dy = i + 0.5f - r;
			int inset = Math.round(r - (float) Math.sqrt(Math.max(0, r * r - dy * dy)));
			if (w - inset * 2 > 0) g.fill(x + inset, y + i, x + w - inset, y + i + 1, color);
		}
	}

	private static int lerpColor(int a, int b, float t) {
		int out = 0;
		for (int shift = 0; shift <= 24; shift += 8) {
			int ca = (a >>> shift) & 0xFF;
			int cb = (b >>> shift) & 0xFF;
			out |= (Math.round(ca + (cb - ca) * t) & 0xFF) << shift;
		}
		return out;
	}

	/** The slider's node in the current layout, by id. */
	private Node sliderNode(String id) {
		for (Panel p : panels) {
			Node n = byType(p.node(), "slider", id);
			if (n != null) return n;
		}
		return null;
	}

	private static Node byType(Node n, String type, String id) {
		if (n.type.equals(type) && id.equals(n.id)) return n;
		for (Node c : n.children) {
			Node f = byType(c, type, id);
			if (f != null) return f;
		}
		return null;
	}

	/** Flips a checkbox or switch and sends its "change" (with the new state). */
	void flip(Node n) {
		UiCheck c = checks.get(n.id);
		if (c == null) return;
		c.flip(System.currentTimeMillis());
		minecraft.getSoundManager().play(net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(
				net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK.value(), c.value ? 1.4F : 1.1F, 0.25F));
		JsonObject change = n.obj("change");
		if (change != null) send(change);
	}

	/** Self-test: flips the checkbox or switch {@code id} as a click would. */
	void flip(String id) {
		for (Panel p : panels) {
			Node n = byType(p.node(), "check", id);
			if (n != null) {
				flip(n);
				return;
			}
		}
	}

	private void slideTo(Node n, double mx) {
		UiSlider sl = sliders.get(n.id);
		if (sl == null) return;
		int x0 = n.x + 3;
		int x1 = n.x + n.w - 3;
		if (sl.setFraction((mx - x0 - 2) / Math.max(1, x1 - x0 - 4))) {
			minecraft.getSoundManager().play(net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(
					net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK.value(), 2.0F, 0.08F));
		}
	}

	/** Rows of a field of several lines (node "rows", 2..20). */
	private static int rows(Node n) {
		return Math.max(1, Math.min(20, n.num("rows", 1)));
	}

	/** A field of several lines: wrapped, scrolled so the caret's line shows, a bar when it goes on. */
	private void inputLines(GuiGraphicsExtractor g, Node n, UiField f, int x0, int room, int ty, boolean on, boolean focus) {
		var lines = f.wrap(room - 4, s -> font.width(s));
		int rows = rows(n);
		f.scrollLinesTo(lines, rows);
		int caretLine = UiField.lineOf(lines, f.cursor);
		g.enableScissor(n.x + 1, n.y + 1, n.x + n.w - 1, n.y + n.h - 1);
		for (int i = f.topLine; i < Math.min(lines.size(), f.topLine + rows); i++) {
			int[] r = lines.get(i);
			int y = ty + (i - f.topLine) * UiTree.LINE;
			if (focus && f.hasSelection()) {
				int a = Math.max(r[0], f.selStart());
				int b = Math.min(r[1], f.selEnd());
				// The line break (or the space the line wrapped at) after it is selected too: a little more.
				boolean past = f.selEnd() > r[1] && f.selStart() <= r[1];
				if (b > a || past) {
					int sx0 = x0 + font.width(f.text.substring(r[0], Math.min(a, r[1])));
					int sx1 = x0 + font.width(f.text.substring(r[0], Math.max(Math.min(a, r[1]), b))) + (past ? 3 : 0);
					g.fill(sx0, y - 1, sx1, y + 9, SELECTION);
				}
			}
			g.text(font, Component.literal(f.text.substring(r[0], r[1])), x0, y, on ? Theme.FG : Theme.DISABLED, false);
			if (focus && i == caretLine && caretOn()) {
				int cx = x0 + font.width(f.text.substring(r[0], Math.max(r[0], Math.min(f.cursor, r[1]))));
				g.fill(cx, y - 1, cx + 1, y + 9, Theme.FG);
			}
		}
		g.disableScissor();
		if (lines.size() > rows) {
			int h = n.h - 6;
			int th = Math.max(6, h * rows / lines.size());
			int ty0 = n.y + 3 + (h - th) * f.topLine / Math.max(1, lines.size() - rows);
			g.fill(n.x + n.w - 4, ty0, n.x + n.w - 2, ty0 + th, Theme.FAINT);
		}
		// How much is left, under the box's corner, once the text is near the limit.
		if (focus && f.text.length() > f.max * 0.8) {
			Component left = Component.literal((f.max - f.text.length()) + "");
			g.text(font, left, n.x + n.w - 6 - font.width(left), n.y + n.h - 10, Theme.FAINT, false);
		}
	}

	/** Behind selected text in a field: the accent, see-through. */
	private static final int SELECTION = (Theme.ACCENT & 0xFFFFFF) | 0x70000000;

	private static boolean caretOn() {
		return System.currentTimeMillis() / 500 % 2 == 0;
	}

	private void tabs(GuiGraphicsExtractor g, Node n, int mx, int my) {
		card(g, n.x, n.y, n.x + n.w, n.y + n.h, Theme.MUTED_BG, 0);
		Node active = null;
		for (Node t : n.children) {
			if (t.flag("active")) active = t;
		}
		boolean labelled = current.labelled(n, active);
		for (int i = 0; i < n.children.size(); i++) {
			Node t = n.children.get(i);
			boolean on = t.flag("active");
			boolean hover = t.over(mx, my);
			if (on) card(g, t.x, t.y, t.x + t.w, t.y + t.h, 0xFF09090B, 0xFF27272A);
			else if (hover) card(g, t.x, t.y, t.x + t.w, t.y + t.h, Theme.HOVER_BG, 0);
			int mid = t.x + t.w / 2;
			int iy = t.y + (t.h - 16) / 2;
			ItemStack icon = item(t.str("icon", "minecraft:paper"));
			Component label = Component.literal(t.str("text", ""));
			if (on && labelled) {
				int w = 16 + 3 + font.width(label);
				int ix = mid - w / 2;
				g.item(icon, ix, iy);
				g.text(font, label, ix + 19, iy + 4, Theme.FG, false);
			} else {
				g.item(icon, mid - 8, iy);
			}
		}
	}

	/**
	 * A hall event's looping 3D scene (MineHouse End): the stage, the darkness over it with the
	 * glowing mobs on top, a countdown bar, and the step's caption under it.
	 */
	/** A guide's scene (node "stage"), drawn by {@link StageRenderer} on a dark card. */
	private void stage(GuiGraphicsExtractor g, Node n) {
		UiStage st = n.id == null ? null : stages.get(n.id);
		int x0 = n.x, y0 = n.y, x1 = n.x + n.w, y1 = n.y + n.h;
		card(g, x0, y0, x1, y1, 0xFF0C0C10, color(n, "border", Theme.BORDER));
		if (st == null || st.width <= 0) return;
		// "spin": the stage turns by itself, slowly, until the player takes hold of it (then it stays where they put it).
		if (n.flag("spin") && !n.id.equals(turning)) {
			long now = System.currentTimeMillis();
			if (st.spinAt != 0) st.yaw = Mth.wrapDegrees(st.yaw + (now - st.spinAt) * 0.03F);
			st.spinAt = now;
		} else {
			st.spinAt = 0;
		}
		// The model's diagonal fills about three quarters of the shorter side.
		float span = (float) Math.sqrt(st.width * st.width + st.depth * st.depth);
		float scale = Math.min(n.w, n.h * 1.4F) * 0.78F / Math.max(1F, span);
		float lift = (n.h * 0.18F) / scale;
		if (st.height > 0) {
			// A tall build (a still is seven layers and a floor) must not stick out of the top: fit the whole height, tipped
			// by the pitch, and put the middle of it in the middle of the box.
			double tip = Math.toRadians(st.pitch);
			float tall = (float) (st.height * Math.cos(tip) + span * Math.sin(tip));
			scale = Math.min(scale, (n.h - 8F) / Math.max(1F, tall));
			lift = (float) (st.height * Math.cos(tip) / 2.0);
		}
		var clip = g.scissorStack.peek();
		g.guiRenderState.addPicturesInPictureState(new StageRenderer.State(st.frame(System.currentTimeMillis()), st.width, st.depth,
				st.yaw, st.pitch, lift, x0 + 1, y0 + 1, x1 - 1, y1 - 1, scale, clip));
	}

	private void explainer(GuiGraphicsExtractor g, Node n) {
		float t = (System.currentTimeMillis() - openedAt) / 1000f;
		Explainer.Frame f;
		try {
			f = Explainer.frame(n.str("scene", ""), t, pro.minehouse.menu.Tr.russian());
		} catch (RuntimeException e) {
			Explainer.warnOnce("scene " + n.str("scene", ""), e);
			f = null;
		}
		if (f == null) return;
		int x0 = n.x;
		int y0 = n.y;
		int x1 = n.x + n.w;
		int y1 = n.y + n.h;
		// Caption: up to two lines under the stage.
		var lines = font.split(Component.literal(f.caption()), n.w - 10);
		if (lines.size() > 2) lines = lines.subList(0, 2);
		int capH = 6 + lines.size() * 9;
		int sy1 = y1 - capH;
		card(g, x0, y0, x1, y1, f.bg(), color(n, "border", Theme.BORDER));
		float scale = n.w / 7f;
		float lift = (sy1 - y0) * 0.3f / scale;
		var clip = g.scissorStack.peek();
		g.guiRenderState.addPicturesInPictureState(new ExplainerRenderer.State(f.world(), 18, 14, lift, x0 + 1, y0 + 1, x1 - 1, sy1, scale, clip));
		if (f.dark() > 0) g.fill(x0 + 1, y0 + 1, x1 - 1, sy1, (int) (f.dark() * 255) << 24 | 0x05050A);
		if (!f.glow().isEmpty()) {
			g.guiRenderState.addPicturesInPictureState(new ExplainerRenderer.State(f.glow(), 18, 14, lift, x0 + 1, y0 + 1, x1 - 1, sy1, scale, clip));
		}
		if (f.bar() >= 0) {
			int bx0 = x0 + 10;
			int bx1 = x1 - 10;
			g.fill(bx0, y0 + 14, bx1, y0 + 18, 0xFF3F3F46);
			int fill = bx0 + Math.round((bx1 - bx0) * f.bar());
			if (fill > bx0) g.fill(bx0, y0 + 14, fill, y0 + 18, f.bar() < 0.25f ? 0xFFEF4444 : 0xFFF87171);
		}
		// A dot per step, top right.
		for (int i = 0; i < f.steps(); i++) {
			int dx = x1 - 6 - (f.steps() - i) * 6;
			g.fill(dx, y0 + 6, dx + 3, y0 + 9, i == f.step() ? Theme.ACCENT : 0xFF52525B);
		}
		g.fill(x0 + 1, sy1, x1 - 1, y1 - 1, 0xC0000000);
		for (int i = 0; i < lines.size(); i++) {
			var line = lines.get(i);
			g.text(font, line, x0 + (n.w - font.width(line)) / 2, sy1 + 4 + i * 9, Theme.FG, false);
		}
		float loop = (t % f.length()) / f.length();
		g.fill(x0 + 1, sy1 - 1, x0 + 1 + Math.round((n.w - 2) * loop), sy1, 0x60FFFFFF);
	}

	private void model(GuiGraphicsExtractor g, Node n, boolean hot, float time) {
		ItemStackRenderState state = modelState(n);
		if (state == null) return;
		String spin = n.str("spin", "hover");
		// "yaw": the turn at rest, degrees (35 = the wearer's front, three-quarter; things on the back send 215).
		int rest = n.num("yaw", 35);
		float yaw = switch (spin) {
			case "always" -> time * 4 + rest - 35;
			case "none" -> rest;
			default -> hot ? time * 4 + rest - 35 : rest;
		};
		float scale = n.num("scale", (int) (Math.min(n.w, n.h) * 0.875f));
		g.guiRenderState.addPicturesInPictureState(new WardrobePreview.State(null, 0, state, yaw,
				n.x + 1, n.y, n.x + n.w - 1, n.y + n.h, scale, g.scissorStack.peek()));
	}

	private ItemStackRenderState modelState(Node n) {
		if (!itemsReady()) return null;
		String model = n.str("model");
		Identifier modelId = model == null ? null : Identifier.tryParse(model);
		if (modelId == null) return null;
		int frames = Math.max(1, n.num("frames", 1));
		int fps = Mth.clamp(n.num("fps", 20), 1, 20);
		int frame = frames > 1 ? (int) Math.floorMod(System.currentTimeMillis() * fps / 1000, (long) frames) : -1;
		Integer rgb = n.json.has("rgb") ? n.num("rgb", 0) : null;
		ItemDisplayContext context = switch (n.str("context", "head")) {
			case "fixed" -> ItemDisplayContext.FIXED;
			case "gui" -> ItemDisplayContext.GUI;
			default -> ItemDisplayContext.HEAD;
		};
		String k = model + "#" + rgb + "#" + frame + "#" + context;
		return models.computeIfAbsent(k, x -> {
			ItemStack stack = new ItemStack(Items.PAPER);
			stack.set(DataComponents.ITEM_MODEL, modelId);
			if (rgb != null) stack.set(DataComponents.DYED_COLOR, new DyedItemColor(rgb));
			if (frame >= 0) stack.set(DataComponents.CUSTOM_MODEL_DATA, new CustomModelData(List.of(), List.of(), List.of("f" + frame), List.of()));
			ItemStackRenderState out = new ItemStackRenderState();
			minecraft.getItemModelResolver().updateForTopItem(out, stack, context, minecraft.level, null, 0);
			return out;
		});
	}

	/** Item stacks can be made only once the game has bound item components (in a world; not on the title screen). */
	private static boolean itemsReady() {
		return Items.PAPER.builtInRegistryHolder().areComponentsBound();
	}

	private ItemStack item(String id) {
		return item(id, null);
	}

	/** {@code model}: an item_model to show instead (server items sent as a vanilla item with their own model). */
	private ItemStack item(String id, String model) {
		if (!itemsReady()) return ItemStack.EMPTY;
		return items.computeIfAbsent(model == null ? id : id + "#" + model, k -> {
			Identifier i = Identifier.tryParse(id);
			var item = i == null ? null : BuiltInRegistries.ITEM.getValue(i);
			ItemStack stack = new ItemStack(item == null ? Items.BARRIER : item);
			Identifier m = model == null ? null : Identifier.tryParse(model);
			if (m != null) stack.set(net.minecraft.core.component.DataComponents.ITEM_MODEL, m);
			return stack;
		});
	}

	private void swatch(GuiGraphicsExtractor g, Node n, boolean hover) {
		int rgb = n.num("rgb", 0) & 0xFFFFFF;
		boolean on = n.flag("selected");
		if (on || hover) card(g, n.x - 2, n.y - 2, n.x + n.w + 2, n.y + n.h + 2, 0, on ? Theme.ACCENT : Theme.FAINT);
		card(g, n.x, n.y, n.x + n.w, n.y + n.h, 0xFF000000 | rgb, 0x30FFFFFF);
		String label = n.str("label");
		if (label != null) {
			Component c = Component.literal(label);
			g.text(font, c, n.x + n.w / 2 - font.width(c) / 2 + 1, n.y + 2, rgb > 0x808080 ? 0xFF18181B : 0xFFFFFFFF, false);
		}
	}

	/** {@code y} is one pixel above the text line; the 9×7 MineHouse coin sits on the digits' cap height, 1:1 pixels. */
	private void coin(GuiGraphicsExtractor g, int x, int y, boolean ender) {
		if (ender) {
			g.blit(RenderPipelines.GUI_TEXTURED, ENDER_COIN, x, y, 0.0F, 0.0F, 8, 8, 16, 16, 16, 16, 0xFFFFFFFF);
		} else {
			g.blit(RenderPipelines.GUI_TEXTURED, COIN, x, y + 1, 0.0F, 0.0F, 9, 7, 9, 7, 9, 7, 0xFFFFFFFF);
		}
	}

	private void drawMarkers(GuiGraphicsExtractor g, int mx, int my) {
		for (int i = 0; i < markers.size(); i++) {
			Marker m = markers.get(i);
			int x = markerXY[i * 2];
			int y = markerXY[i * 2 + 1];
			if (x < -100) continue;
			if (m.at().equals(linkTo) && linkFrom >= 0 && linkFrom < panels.size()) {
				Node from = panels.get(linkFrom).node();
				dashedLine(g, from.x, from.y + 14, x, y, (Theme.ACCENT & 0xFFFFFF) | 0xC0000000);
			}
		}
		for (int i = 0; i < markers.size(); i++) {
			Marker m = markers.get(i);
			int x = markerXY[i * 2];
			int y = markerXY[i * 2 + 1];
			if (x < -100) continue;
			boolean hover = Math.abs(mx - x) <= 6 && Math.abs(my - y) <= 6;
			dot(g, x, y, m.active() ? Theme.ACCENT : hover ? Theme.FG : 0xFFD4D4D8, m.active());
			if (hover && m.tooltip() != null) g.setTooltipForNextFrame(font, Component.literal(m.tooltip()), mx, my);
		}
	}

	/** The key hints along the bottom, like keyboard shortcuts on the site. */
	private void drawHints(GuiGraphicsExtractor g) {
		if (hints.isEmpty()) {
			barX0 = barY0 = barX1 = barY1 = 0;
			return;
		}
		int w = 12;
		for (String[] p : hints) w += font.width(p[0]) + 8 + 4 + font.width(p[1]) + 12;
		barX0 = width / 2 - w / 2;
		barY0 = height - 26;
		barX1 = barX0 + w;
		barY1 = barY0 + 18;
		card(g, barX0, barY0, barX1, barY1, Theme.CARD, Theme.BORDER);
		int x = barX0 + 12;
		for (String[] p : hints) {
			int kw = font.width(p[0]) + 8;
			card(g, x, barY0 + 3, x + kw, barY0 + 15, 0, 0xFF3F3F46);
			g.text(font, Component.literal(p[0]), x + 4, barY0 + 5, Theme.FG, false);
			x += kw + 4;
			g.text(font, Component.literal(p[1]), x, barY0 + 5, Theme.MUTED, false);
			x += font.width(p[1]) + 12;
		}
	}

	/** A card with 3 px rounded corners: background and a 1 px border, without overlapping (the background is see-through). */
	public static void card(GuiGraphicsExtractor g, int x0, int y0, int x1, int y1, int bg, int border) {
		if (bg != 0) {
			g.fill(x0 + 3, y0 + 1, x1 - 3, y0 + 2, bg);
			g.fill(x0 + 2, y0 + 2, x1 - 2, y0 + 3, bg);
			g.fill(x0 + 1, y0 + 3, x1 - 1, y1 - 3, bg);
			g.fill(x0 + 2, y1 - 3, x1 - 2, y1 - 2, bg);
			g.fill(x0 + 3, y1 - 2, x1 - 3, y1 - 1, bg);
		}
		if (border == 0) return;
		g.fill(x0 + 3, y0, x1 - 3, y0 + 1, border);
		g.fill(x0 + 3, y1 - 1, x1 - 3, y1, border);
		g.fill(x0, y0 + 3, x0 + 1, y1 - 3, border);
		g.fill(x1 - 1, y0 + 3, x1, y1 - 3, border);
		g.fill(x0 + 1, y0 + 2, x0 + 2, y0 + 3, border);
		g.fill(x0 + 2, y0 + 1, x0 + 3, y0 + 2, border);
		g.fill(x1 - 2, y0 + 2, x1 - 1, y0 + 3, border);
		g.fill(x1 - 3, y0 + 1, x1 - 2, y0 + 2, border);
		g.fill(x0 + 1, y1 - 3, x0 + 2, y1 - 2, border);
		g.fill(x0 + 2, y1 - 2, x0 + 3, y1 - 1, border);
		g.fill(x1 - 2, y1 - 3, x1 - 1, y1 - 2, border);
		g.fill(x1 - 3, y1 - 2, x1 - 2, y1 - 1, border);
	}

	private static void dashedLine(GuiGraphicsExtractor g, int ax, int ay, int bx, int by, int color) {
		double len = Math.hypot(bx - ax, by - ay);
		int steps = (int) (len / 2);
		for (int i = 0; i < steps; i++) {
			if (i % 3 == 2) continue;
			int x = (int) Math.round(ax + (bx - ax) * (double) i / steps);
			int y = (int) Math.round(ay + (by - ay) * (double) i / steps);
			g.fill(x, y, x + 1, y + 1, color);
		}
	}

	private static void dot(GuiGraphicsExtractor g, int x, int y, int color, boolean ring) {
		g.fill(x - 1, y - 2, x + 2, y + 3, color);
		g.fill(x - 2, y - 1, x + 3, y + 2, color);
		if (ring) {
			int c = (color & 0xFFFFFF) | 0x70000000;
			g.fill(x - 2, y - 5, x + 3, y - 4, c);
			g.fill(x - 2, y + 5, x + 3, y + 6, c);
			g.fill(x - 5, y - 2, x - 4, y + 3, c);
			g.fill(x + 5, y - 2, x + 6, y + 3, c);
			g.fill(x - 4, y - 4, x - 3, y - 3, c);
			g.fill(x + 4, y - 4, x + 5, y - 3, c);
			g.fill(x - 4, y + 4, x - 3, y + 5, c);
			g.fill(x + 4, y + 4, x + 5, y + 5, c);
		}
	}

	// ------------------------------------------------------------------ wheel

	/** How much the wheel is scaled down to fit a small screen. */
	private float wheelScale() {
		int need = 2 * (UiWheel.RADIUS + UiWheel.TILE) + 90;
		return Math.min(1.0F, (height - 40) / (float) need);
	}

	private int[] wheelCenter() {
		return new int[] {width / 2, (int) (height / 2 - 18 * wheelScale())};
	}

	private void drawWheel(GuiGraphicsExtractor g, int mx, int my) {
		if (testMouse != null) {
			mx = testMouse[0];
			my = testMouse[1];
		}
		float k = wheelScale();
		int[] c = wheelCenter();
		int hover = wheel.pick(c[0], c[1], mx, my);
		if (hover != wheelHover) {
			wheelHover = hover;
			if (hover >= 0) minecraft.getSoundManager().play(net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(
					net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK, 1.8F));
		}
		float open = UiWheel.clamp01((System.currentTimeMillis() - openedAt) / 160F);
		var pose = g.pose();
		pose.pushMatrix();
		pose.translate(c[0], c[1]);
		pose.scale(k, k);
		pose.translate(-c[0], -c[1]);
		wheel.draw(this, g, font, c[0], c[1], open, hover, wheelGrow);
		pose.popMatrix();
		drawHints(g);
	}

	ItemStack wheelItem(UiWheel.Slot slot) {
		return item(slot.item(), slot.model());
	}

	/** The wheel's middle when it has no face (a pet), or null. */
	ItemStack wheelCenterItem(UiWheel wheel) {
		return wheel.item == null ? null : item(wheel.item, wheel.model);
	}

	/**
	 * Since 26.x the game reads the keyboard through SDL, and SDL sends typed characters only while
	 * text input is on (SDL_StartTextInput): vanilla EditBox turns it on when it gets focus. Our fields
	 * aren't EditBoxes, so we do the same, or charTyped never comes (Timur 28.11: the post window
	 * had a caret but took no letters). Called every frame, acts only on a change.
	 */
	private void syncTextInput() {
		boolean want = focused != null && wheel == null && fields.containsKey(focused);
		if (want == textInput) return;
		textInput = want;
		minecraft.onTextInputFocusChange(this, want);
	}

	@Override
	public void tick() {
		super.tick();
		syncTextInput();
		sendInputChanges();
		if (!com.mojang.blaze3d.platform.InputConstants.isKeyDown(com.mojang.blaze3d.platform.InputConstants.KEY_LSHIFT)
				&& !com.mojang.blaze3d.platform.InputConstants.isKeyDown(com.mojang.blaze3d.platform.InputConstants.KEY_RSHIFT)) shiftArmed = true;
		for (int i = 0; i < wheelGrow.length; i++) wheelGrow[i] = UiWheel.approach(wheelGrow[i], i == wheelHover ? 1 : 0, 0.5F);
	}

	/** How long typing has to pause before an input's "change" goes out. */
	private static final long CHANGE_PAUSE_MS = 250;

	/**
	 * An input with a "change" click sends it when what is typed stands still for a moment
	 * (search as you type, Тимур 01.12); Enter still sends "submit" at once.
	 */
	private void sendInputChanges() {
		long now = System.currentTimeMillis();
		for (Map.Entry<String, UiField> e : fields.entrySet()) {
			UiField f = e.getValue();
			if (!f.text.equals(f.changeSeen)) {
				f.changeSeen = f.text;
				f.changedAt = now;
			}
			if (f.text.equals(f.changeSent) || now - f.changedAt < CHANGE_PAUSE_MS) continue;
			Node n = null;
			for (Panel p : panels) {
				n = byId(p.node(), e.getKey());
				if (n != null) break;
			}
			JsonObject change = n == null || n.flag("disabled") ? null : n.obj("change");
			f.changeSent = f.text;
			if (change != null) {
				send(change);
				return; // one per tick: the answer re-lays the window
			}
		}
	}

	private boolean chooseWheel(int index) {
		if (wheel == null || index < 0 || index >= wheel.slots.size() || wheelChosen) return false;
		JsonObject click = wheel.slots.get(index).click();
		if (click == null) return false;
		wheelChosen = true;
		send(click);
		return true;
	}

	/** The node of the focused field in the current layout (for its submit click). */
	private Node focusedNode() {
		if (focused == null) return null;
		for (Panel p : panels) {
			Node n = byId(p.node(), focused);
			if (n != null) return n;
		}
		return null;
	}

	private static Node byId(Node n, String id) {
		if (n.type.equals("input") && id.equals(n.id)) return n;
		for (Node c : n.children) {
			Node f = byId(c, id);
			if (f != null) return f;
		}
		return null;
	}

	@Override
	public boolean charTyped(net.minecraft.client.input.CharacterEvent event) {
		UiField f = focused == null ? null : fields.get(focused);
		if (f != null && wheel == null) {
			if (event.isAllowedChatCharacter()) f.insert(event.codepointAsString());
			return true;
		}
		return super.charTyped(event);
	}

	@Override
	public boolean keyPressed(net.minecraft.client.input.KeyEvent event) {
		UiField f = focused == null || wheel != null ? null : fields.get(focused);
		if (f != null && !event.isEscape() && !suggestShown.isEmpty()) {
			if (event.isUp() || event.isDown()) {
				suggestPick = Math.floorMod(suggestPick + (event.isUp() ? -1 : 1), suggestShown.size());
				return true;
			}
			if (event.isCycleFocus() || event.isConfirmation()) {
				takeSuggest(suggestShown.get(Math.min(suggestPick, suggestShown.size() - 1)));
				return true;
			}
		}
		if (f != null && !event.isEscape()) {
			fieldKey(f, event);
			// Typing doesn't reach the game's keys (inventory, chat, ...).
			return true;
		}
		if (f == null && wheel == null && railPanel() != null) {
			int key = event.key();
			if (key == com.mojang.blaze3d.platform.InputConstants.KEY_A || event.isLeft()) return stepRail(-1);
			if (key == com.mojang.blaze3d.platform.InputConstants.KEY_D || event.isRight()) return stepRail(1);
		}
		if (f == null && wheel == null && event.isCycleFocus() && !fields.isEmpty()) {
			cycleFocus(event.hasShiftDown());
			return true;
		}
		if (wheel != null) {
			int key = event.key();
			// The wheel's own key, if it has one: held and let go like the right button.
			if (InteractKey.matches(event)) {
				keyHeld = true;
				return true;
			}
			if (key >= com.mojang.blaze3d.platform.InputConstants.KEY_1 && key <= com.mojang.blaze3d.platform.InputConstants.KEY_9) {
				return chooseWheel(key - com.mojang.blaze3d.platform.InputConstants.KEY_1) || true;
			}
			// Shift closes it, as it does the wheel in the world.
			if (key == com.mojang.blaze3d.platform.InputConstants.KEY_LSHIFT || key == com.mojang.blaze3d.platform.InputConstants.KEY_RSHIFT) {
				if (shiftArmed) onClose();
				return true;
			}
		}
		return super.keyPressed(event);
	}

	/**
	 * The keys of a text field, as in any text box of the system: Ctrl+A/C/X/V/Z/Y, Shift with the
	 * arrows, Home/End and the mouse select; Ctrl (Option on a Mac) moves and deletes by words. On a
	 * Mac the shortcuts are on Cmd, Cmd+arrows go to the line's start and end, Cmd+Backspace deletes
	 * to the line's start (Timur 29.11: Ctrl+A did nothing, there was no selection at all).
	 */
	private void fieldKey(UiField f, net.minecraft.client.input.KeyEvent event) {
		int key = event.key();
		boolean mac = net.minecraft.client.input.InputQuirks.REPLACE_CTRL_KEY_WITH_CMD_KEY;
		// Ctrl on Windows and Linux, Cmd on a Mac.
		boolean cmd = event.hasControlDownWithQuirk();
		boolean shift = event.hasShiftDown();
		boolean word = mac ? event.hasAltDown() : event.hasControlDown();
		int sk = event.shortcutKey();
		Node n = focusedNode();
		java.util.function.Supplier<List<int[]>> lines = () -> f.wrap((n == null ? 200 : n.w) - 14, s -> font.width(s));
		if (event.isConfirmation() && f.multiline && !event.hasControlDown() && !cmd) {
			f.insert("\n");
		} else if (event.isConfirmation()) {
			JsonObject submit = n == null || n.flag("disabled") ? null : n.obj("submit");
			if (submit != null) send(submit);
		} else if (event.isSelectAll()) {
			f.selectAll();
		} else if (event.isCopy()) {
			if (f.hasSelection()) minecraft.keyboardHandler.setClipboard(f.selected());
		} else if (event.isCut()) {
			if (f.hasSelection()) minecraft.keyboardHandler.setClipboard(f.cut());
		} else if (event.isPaste()) {
			f.paste(minecraft.keyboardHandler.getClipboard());
		} else if (cmd && !event.hasAltDown() && sk == 'z') {
			if (shift) f.redo();
			else f.undo();
		} else if (cmd && !shift && !event.hasAltDown() && sk == 'y' && !mac) {
			f.redo();
		} else if (key == com.mojang.blaze3d.platform.InputConstants.KEY_BACKSPACE) {
			if (mac && cmd) f.backspaceLine();
			else f.backspace(word);
		} else if (key == com.mojang.blaze3d.platform.InputConstants.KEY_DELETE) {
			if (mac && cmd) f.deleteLine();
			else f.delete(word);
		} else if (event.isUp() || event.isDown()) {
			int dir = event.isUp() ? -1 : 1;
			if (mac && cmd) {
				if (dir < 0) f.home(shift);
				else f.end(shift);
			} else if (f.multiline) {
				f.vertical(dir, lines.get(), s -> font.width(s), shift);
			} else if (dir < 0) {
				f.home(shift);
			} else {
				f.end(shift);
			}
		} else if (event.isLeft() || event.isRight()) {
			boolean left = event.isLeft();
			if (mac && cmd) {
				// Cmd+arrow: to the start or end of the line.
				if (f.multiline) {
					if (left) f.lineHome(lines.get(), shift);
					else f.lineEnd(lines.get(), shift);
				} else if (left) {
					f.home(shift);
				} else {
					f.end(shift);
				}
			} else if (left) {
				f.left(word, shift);
			} else {
				f.right(word, shift);
			}
		} else if (key == com.mojang.blaze3d.platform.InputConstants.KEY_HOME || key == com.mojang.blaze3d.platform.InputConstants.KEY_END) {
			boolean home = key == com.mojang.blaze3d.platform.InputConstants.KEY_HOME;
			// Ctrl+Home/End (Cmd on a Mac): the whole text; alone, in several lines: the line.
			if (f.multiline && !cmd && !event.hasControlDown()) {
				if (home) f.lineHome(lines.get(), shift);
				else f.lineEnd(lines.get(), shift);
			} else if (home) {
				f.home(shift);
			} else {
				f.end(shift);
			}
		} else if (f.multiline && (key == com.mojang.blaze3d.platform.InputConstants.KEY_PAGEUP || key == com.mojang.blaze3d.platform.InputConstants.KEY_PAGEDOWN)) {
			int dir = key == com.mojang.blaze3d.platform.InputConstants.KEY_PAGEUP ? -1 : 1;
			for (int i = 0, r = n == null ? 1 : rows(n); i < r; i++) f.vertical(dir, lines.get(), s -> font.width(s), shift);
		} else if (event.isCycleFocus()) {
			cycleFocus(event.hasShiftDown());
		}
	}

	/** Tab: the next field (in the order they are in the window). */
	private void cycleFocus(boolean back) {
		List<String> order = new ArrayList<>();
		for (Panel p : panels) fieldOrder(p.node(), order);
		if (order.isEmpty()) return;
		int i = focused == null ? -1 : order.indexOf(focused);
		i = back ? (i <= 0 ? order.size() - 1 : i - 1) : (i + 1) % order.size();
		focused = order.get(i);
		fields.get(focused).end();
	}

	private void fieldOrder(Node n, List<String> out) {
		if (n.type.equals("input") && n.id != null && fields.containsKey(n.id) && !n.flag("disabled")) out.add(n.id);
		for (Node c : n.children) fieldOrder(c, out);
	}

	// ------------------------------------------------------------------ input

	/** The deepest node under the mouse that passes the test (grids only where they are visible). */
	private Node find(double mx, double my, java.util.function.Predicate<Node> test) {
		for (int i = panels.size() - 1; i >= 0; i--) {
			Node hit = find(panels.get(i).node(), mx, my, test);
			if (hit != null) return hit;
		}
		return null;
	}

	private Node find(Node n, double mx, double my, java.util.function.Predicate<Node> test) {
		if (!n.over(mx, my)) return null;
		for (int i = n.children.size() - 1; i >= 0; i--) {
			Node c = n.children.get(i);
			if ((n.type.equals("grid") || scrollRoots.containsKey(n)) && (c.y + c.h <= n.y || c.y >= n.y + n.h)) continue;
			Node hit = find(c, mx, my, test);
			if (hit != null) return hit;
		}
		return n.over(mx, my) && test.test(n) ? n : null;
	}

	private boolean overPanel(double mx, double my) {
		for (Panel p : panels) {
			if (p.node().over(mx, my)) return true;
		}
		return false;
	}

	private void send(JsonObject click) {
		if (click.has("url")) {
			try {
				URI uri = URI.create(click.get("url").getAsString());
				confirmingLink = true; // this screen comes back after the confirmation
				UiScreen self = this;
				minecraft.gui.setScreen(new ConfirmLinkScreen(accept -> {
					if (accept) com.mojang.blaze3d.Blaze3D.openUri(uri);
					minecraft.gui.setScreen(self);
				}, uri, true));
			} catch (IllegalArgumentException e) {
				// Not a link.
			}
			return;
		}
		if (click.has("close")) {
			onClose();
			return;
		}
		JsonObject msg = new JsonObject();
		msg.addProperty("window", id);
		msg.addProperty("rev", rev);
		msg.add("click", click);
		if (!fields.isEmpty() || !sliders.isEmpty() || !checks.isEmpty() || !ranges.isEmpty()) {
			JsonObject inputs = new JsonObject();
			ranges.forEach((k, r) -> inputs.addProperty(k, r.text()));
			fields.forEach((k, f) -> inputs.addProperty(k, f.text));
			sliders.forEach((k, sl) -> inputs.addProperty(k, sl.text()));
			checks.forEach((k, c) -> inputs.addProperty(k, c.text()));
			msg.add("inputs", inputs);
		}
		UiNet.send(msg);
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		double mx = event.x();
		double my = event.y();
		if (wheel != null) {
			if (event.button() == com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_RIGHT) {
				rightHeld = true;
				return true;
			}
			if (InteractKey.matchesMouse(event) && event.button() != com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT) {
				keyHeld = true;
				return true;
			}
			if (event.button() == com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT) {
				int[] c = wheelCenter();
				chooseWheel(wheel.pick(c[0], c[1], mx, my));
				return true;
			}
		}
		if (event.button() != com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT) {
			return super.mouseClicked(event, doubleClick);
		}
		if (suggestBox != null && mx >= suggestBox[0] && mx < suggestBox[0] + suggestBox[2] && my >= suggestBox[1] && my < suggestBox[1] + suggestBox[3]) {
			int i = (int) ((my - suggestBox[1] - 1) / SUGGEST_ROW);
			if (i >= 0 && i < suggestShown.size()) takeSuggest(suggestShown.get(i));
			return true;
		}
		if (fittingScene()) {
			for (int i = 0; i < markers.size(); i++) {
				if (Math.abs(mx - markerXY[i * 2]) <= 6 && Math.abs(my - markerXY[i * 2 + 1]) <= 6 && markers.get(i).click() != null) {
					send(markers.get(i).click());
					return true;
				}
			}
		}
		Node bar = trackAt(mx, my);
		if (bar != null) {
			int[] th = thumb(bar);
			// On the thumb: drag it from where it was taken; on the track: jump there.
			scrollDragOffset = my >= th[0] && my < th[1] ? my - th[0] : (th[1] - th[0]) / 2.0;
			scrollDrag = bar;
			dragScroll(bar, my);
			return true;
		}
		Node field = find(mx, my, n -> n.type.equals("input") && n.id != null && fields.containsKey(n.id) && !n.flag("disabled"));
		if (field != null) {
			boolean same = field.id.equals(focused);
			focused = field.id;
			UiField f = fields.get(field.id);
			// Shift+click stretches the selection; a click into a field that was not focused starts afresh.
			placeCaret(field, f, mx, my, same && event.hasShiftDown());
			if (doubleClick) f.selectWord();
			else selectingField = field.id;
			return true;
		}
		focused = null;
		Node line = find(mx, my, n -> n.type.equals("timeline") && n.id != null && ranges.containsKey(n.id) && !n.flag("disabled")
				&& my < n.y + UiTree.TIMELINE_TRACK);
		if (line != null) {
			ranging = line.id;
			int[] s = timelineSpan(line);
			ranges.get(line.id).press(timelineFraction(line, mx), 3.0 / Math.max(1, s[1] - s[0]));
			return true;
		}
		Node slider = find(mx, my, n -> n.type.equals("slider") && n.id != null && sliders.containsKey(n.id) && !n.flag("disabled"));
		if (slider != null) {
			sliding = slider.id;
			slideTo(slider, mx);
			return true;
		}
		Node check = find(mx, my, n -> n.type.equals("check") && n.id != null && checks.containsKey(n.id) && !n.flag("disabled"));
		if (check != null) {
			flip(check);
			return true;
		}
		Node stageNode = find(mx, my, n -> n.type.equals("stage") && n.id != null && stages.containsKey(n.id));
		if (stageNode != null) {
			turning = stageNode.id;
			return true;
		}
		Node hit = find(mx, my, n -> n.click() != null || n.dbl() != null);
		if (hit != null) {
			if (hit.click() != null) send(hit.click());
			if (doubleClick && hit.dbl() != null) send(hit.dbl());
			return true;
		}
		if (overPanel(mx, my) || (mx >= barX0 && mx < barX1 && my >= barY0 && my < barY1)) return true;
		if (fittingScene() || look) {
			dragging = true;
			return true;
		}
		return super.mouseClicked(event, doubleClick);
	}

	/** The caret to where the mouse is in the field; {@code select}: the selection runs from where it was. */
	private void placeCaret(Node field, UiField f, double mx, double my, boolean select) {
		if (f.multiline) {
			var lines = f.wrap(field.w - 14, s -> font.width(s));
			f.clickAt(lines, f.topLine + (int) Math.floor((my - field.y - 4) / UiTree.LINE), mx - (field.x + 5), s -> font.width(s), select);
		} else {
			f.clickAt(mx - (field.x + 5), s -> font.width(s), select);
		}
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
		if (ranging != null) {
			Node n = timelineNode(ranging);
			UiRange r = ranges.get(ranging);
			if (n != null && r != null) r.drag(timelineFraction(n, event.x()));
			return true;
		}
		if (selectingField != null) {
			UiField f = fields.get(selectingField);
			Node n = f == null ? null : focusedNode();
			if (n != null && selectingField.equals(focused)) placeCaret(n, f, event.x(), event.y(), true);
			return true;
		}
		if (sliding != null) {
			Node n = sliderNode(sliding);
			if (n != null) slideTo(n, event.x());
			return true;
		}
		if (scrollDrag != null) {
			// The layout is rebuilt every frame: find the same grid again by its id.
			for (Node grid : grids.keySet()) {
				if (key(grid).equals(key(scrollDrag))) {
					scrollDrag = grid;
					dragScroll(grid, event.y());
					return true;
				}
			}
			return true;
		}
		if (turning != null) {
			UiStage st = stages.get(turning);
			if (st != null) {
				st.yaw = Mth.wrapDegrees(st.yaw + (float) dx * 1.5F);
				st.pitch = Mth.clamp(st.pitch + (float) dy * 1.2F, 5F, 85F);
			}
			return true;
		}
		if (dragging && look && !fittingScene() && minecraft.player != null) {
			// As the mouse turns the camera in game: dx/dy are in GUI pixels, the game's are window pixels.
			double sens = minecraft.options.sensitivity().get() * 0.6 + 0.2;
			double k = sens * sens * sens * 8.0 * minecraft.getWindow().getGuiScale();
			minecraft.player.turn(dx * k, dy * k * (minecraft.options.invertMouseY().get() ? -1 : 1));
			return true;
		}
		if (dragging) {
			// Looking at the pet, the drag turns it instead of you.
			if (petFocus()) petYaw = Mth.wrapDegrees(petYaw - (float) dx * 2.5f);
			else previewYaw = Mth.wrapDegrees(previewYaw - (float) dx * 2.5f);
			return true;
		}
		return super.mouseDragged(event, dx, dy);
	}

	@Override
	public boolean keyReleased(net.minecraft.client.input.KeyEvent event) {
		if (wheel != null && InteractKey.matches(event) && keyHeld) {
			keyHeld = false;
			releaseWheelKey();
			return true;
		}
		return super.keyReleased(event);
	}

	/** The wheel key was let go: pick the tile it points at, unless it is the press that opened the wheel. */
	private void releaseWheelKey() {
		if (System.currentTimeMillis() - openedAt <= 250) return;
		Minecraft mc = Minecraft.getInstance();
		double mx = mc.mouseHandler.xpos() * width / mc.getWindow().getScreenWidth();
		double my = mc.mouseHandler.ypos() * height / mc.getWindow().getScreenHeight();
		int[] c = wheelCenter();
		chooseWheel(wheel.pick(c[0], c[1], mx, my));
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		if (wheel != null && keyHeld && InteractKey.matchesMouse(event)) {
			keyHeld = false;
			releaseWheelKey();
			return true;
		}
		// Hold the right button, point, let go. The click that opened the wheel lets go at once: that keeps it open.
		if (wheel != null && event.button() == com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_RIGHT && rightHeld) {
			rightHeld = false;
			if (System.currentTimeMillis() - openedAt > 250) {
				int[] c = wheelCenter();
				chooseWheel(wheel.pick(c[0], c[1], event.x(), event.y()));
			}
			return true;
		}
		dragging = false;
		turning = null;
		scrollDrag = null;
		selectingField = null;
		if (ranging != null) {
			Node n = timelineNode(ranging);
			UiRange r = ranges.get(ranging);
			ranging = null;
			if (r != null) {
				r.release();
				JsonObject change = n == null || n.flag("disabled") ? null : n.obj("change");
				if (change != null && r.changed()) {
					minecraft.getSoundManager().play(net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(
							net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK.value(), 1.6F, 0.2F));
					send(change);
				}
			}
			return true;
		}
		if (sliding != null) {
			Node n = sliderNode(sliding);
			UiSlider sl = sliders.get(sliding);
			sliding = null;
			JsonObject change = n == null || n.flag("disabled") ? null : n.obj("change");
			// Only if it moved from where the server put it (else a click on it would send the same again).
			if (change != null && sl != null && sl.value != sl.server) send(change);
			return true;
		}
		return super.mouseReleased(event);
	}

	@Override
	public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
		if (wheel != null && wheel.voiceVolume() && scrollY != 0) {
			float before = pro.minehouse.menu.voicechat.VoiceVolumes.get(wheel.volume);
			float after = pro.minehouse.menu.voicechat.VoiceVolumes.step(wheel.volume, Math.signum(scrollY));
			if (after != before) {
				wheel.volumeChangedAt = System.currentTimeMillis();
				minecraft.getSoundManager().play(net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(
						net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK.value(), 0.8F + 0.6F * after / pro.minehouse.menu.voicechat.VoiceVolumes.MAX, 0.4F));
			}
			return true;
		}
		for (Map.Entry<Node, Integer> e : grids.entrySet()) {
			Node grid = e.getKey();
			if (grid.over(x, y) && grid.maxScroll > 0) {
				scrolls.put(key(grid), Mth.clamp(e.getValue() - scrollY * 20, 0, grid.maxScroll));
				return true;
			}
		}
		for (Map.Entry<Node, double[]> e : scrollRoots.entrySet()) {
			Node root = e.getKey();
			if (root.over(x, y) && scrollY != 0) {
				double[] sc = e.getValue();
				double at = Mth.clamp(sc[1] - scrollY * 20, 0, sc[0]);
				double[] saved = panelScroll.get((int) sc[2]);
				if (saved != null) saved[0] = at;
				return true;
			}
		}
		if (scrollY != 0 && railPanel() != null) return stepRail(scrollY > 0 ? -1 : 1);
		return super.mouseScrolled(x, y, scrollX, scrollY);
	}
}
