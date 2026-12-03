package pro.minehouse.menu.ui;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import org.joml.Matrix4f;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.BlockModelRenderState;
import net.minecraft.client.renderer.block.BlockModelResolver;
import net.minecraft.client.renderer.block.model.BlockDisplayContext;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ResolvableProfile;
import net.minecraft.world.level.block.state.BlockState;

import pro.minehouse.menu.MinehouseMenu;

/**
 * A node "stage" of a server window: a guide's little scene (MineHouse Guides, GuideStage) drawn
 * in the window, like Ponder. The server sends every part with its cell, turn, lift and size and
 * how many ticks to take to get there; each update animates the parts from where they are drawn
 * now, as display entities interpolate. The player turns the stage by dragging it.
 */
final class UiStage {
	/** How the stage is looked at by default: turned and tipped, degrees. */
	static final float YAW = -30F;
	static final float PITCH = 28F;

	private static BlockModelResolver blockResolver;
	private static BlockDisplayContext blockContext;

	int width;
	int depth;
	/** The finished model's height in cells (node "sh"), 0 when the server does not say: then only the floor is fitted. */
	int height;
	float yaw = YAW;
	/** When the stage was last turned by itself (node flag "spin"), 0 while it is not spinning. */
	long spinAt;
	float pitch = PITCH;
	final Map<String, Part> parts = new LinkedHashMap<>();

	enum Kind {
		BLOCK, ITEM, TEXT
	}

	static final class Piece {
		final Kind kind;
		final Matrix4f local;
		final boolean face;
		BlockModelRenderState block;
		ItemStackRenderState item;
		List<FormattedCharSequence> text = List.of();
		int color = 0xFFFFFFFF;

		Piece(Kind kind, Matrix4f local, boolean face) {
			this.kind = kind;
			this.local = local;
			this.face = face;
		}
	}

	/** x, y, z, yaw (radians, as the server turns parts), lift, grow. */
	static final int VALUES = 6;

	static final class Part {
		final String id;
		final float[] from = new float[VALUES];
		final float[] to = new float[VALUES];
		long start;
		long millis;
		int glow;
		String piecesJson = "";
		List<Piece> pieces = List.of();

		Part(String id) {
			this.id = id;
		}

		/** Where it is drawn at {@code now}. */
		float[] at(long now) {
			float[] v = new float[VALUES];
			float k = millis <= 0 ? 1F : Mth.clamp((now - start) / (float) millis, 0F, 1F);
			for (int i = 0; i < VALUES; i++) v[i] = Mth.lerp(k, from[i], to[i]);
			return v;
		}
	}

	/** Takes the server's new picture of the stage. */
	void update(JsonObject node) {
		width = UiTree.num(node, "sw", width);
		depth = UiTree.num(node, "sd", depth);
		height = UiTree.num(node, "sh", height);
		JsonElement list = node.get("parts");
		if (list == null || !list.isJsonArray()) return;
		long now = System.currentTimeMillis();
		Map<String, Part> next = new LinkedHashMap<>();
		for (JsonElement e : list.getAsJsonArray()) {
			if (!e.isJsonObject()) continue;
			JsonObject o = e.getAsJsonObject();
			String id = UiTree.str(o, "id", null);
			if (id == null) continue;
			float[] target = {f(o, "x"), f(o, "y"), f(o, "z"), f(o, "yaw"), f(o, "lift"), f(o, "grow", 1F)};
			Part part = parts.get(id);
			if (part == null) {
				part = new Part(id);
				System.arraycopy(target, 0, part.from, 0, VALUES);
			} else {
				float[] was = part.at(now);
				System.arraycopy(was, 0, part.from, 0, VALUES);
			}
			System.arraycopy(target, 0, part.to, 0, VALUES);
			part.start = now;
			part.millis = Math.max(0, UiTree.num(o, "ticks", 0)) * 50L;
			part.glow = UiTree.num(o, "glow", 0);
			JsonElement pieces = o.get("pieces");
			String raw = pieces == null ? "" : pieces.toString();
			if (!raw.equals(part.piecesJson)) {
				part.piecesJson = raw;
				part.pieces = pieces != null && pieces.isJsonArray() ? pieces(pieces.getAsJsonArray()) : List.of();
			}
			next.put(id, part);
		}
		parts.clear();
		parts.putAll(next);
	}

	private static float f(JsonObject o, String key) {
		return f(o, key, 0F);
	}

	private static float f(JsonObject o, String key, float fallback) {
		JsonElement e = o.get(key);
		return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isNumber() ? e.getAsFloat() : fallback;
	}

	private static List<Piece> pieces(JsonArray array) {
		List<Piece> out = new ArrayList<>();
		for (JsonElement e : array) {
			if (!e.isJsonObject()) continue;
			JsonObject o = e.getAsJsonObject();
			try {
				Piece piece = piece(o);
				if (piece != null) out.add(piece);
			} catch (RuntimeException ex) {
				MinehouseMenu.LOG.warn("Guide stage: can't draw {}", o, ex);
			}
		}
		return out;
	}

	private static Piece piece(JsonObject o) {
		Matrix4f local = new Matrix4f();
		JsonElement m = o.get("m");
		if (m != null && m.isJsonArray() && m.getAsJsonArray().size() == 16) {
			float[] v = new float[16];
			for (int i = 0; i < 16; i++) v[i] = m.getAsJsonArray().get(i).getAsFloat();
			local.set(v);
		}
		boolean face = o.has("face") && o.get("face").getAsBoolean();
		Minecraft mc = Minecraft.getInstance();
		switch (UiTree.str(o, "k", "")) {
			case "block" -> {
				BlockState state;
				try {
					state = BlockStateParser.parseForBlock(BuiltInRegistries.BLOCK, UiTree.str(o, "state", "minecraft:air"), false).blockState();
				} catch (com.mojang.brigadier.exceptions.CommandSyntaxException ex) {
					return null;
				}
				if (blockResolver == null) {
					blockResolver = new BlockModelResolver(mc.getModelManager());
					blockContext = BlockDisplayContext.create();
				}
				Piece piece = new Piece(Kind.BLOCK, local, face);
				piece.block = new BlockModelRenderState();
				blockResolver.update(piece.block, state, blockContext);
				return piece;
			}
			case "item" -> {
				Identifier id = Identifier.tryParse(UiTree.str(o, "item", "minecraft:barrier"));
				ItemStack stack = new ItemStack(id == null ? Items.BARRIER : BuiltInRegistries.ITEM.getValue(id));
				Identifier model = Identifier.tryParse(UiTree.str(o, "model", ""));
				if (model != null && o.has("model")) stack.set(DataComponents.ITEM_MODEL, model);
				if ("self".equals(UiTree.str(o, "head", null)) && mc.player != null) {
					stack.set(DataComponents.PROFILE, ResolvableProfile.createResolved(mc.player.getGameProfile()));
				}
				ItemDisplayContext context = "none".equals(UiTree.str(o, "ctx", "fixed")) ? ItemDisplayContext.NONE : ItemDisplayContext.FIXED;
				Piece piece = new Piece(Kind.ITEM, local, face);
				piece.item = new ItemStackRenderState();
				mc.getItemModelResolver().updateForTopItem(piece.item, stack, context, mc.level, null, 0);
				return piece;
			}
			case "text" -> {
				Piece piece = new Piece(Kind.TEXT, local, face);
				piece.text = mc.font.split(Component.literal(UiTree.str(o, "text", "")), 240);
				piece.color = 0xFF000000 | UiTree.num(o, "color", 0xFFFFFF);
				return piece;
			}
			default -> {
				return null;
			}
		}
	}

	/** One thing to draw this frame: a piece with its matrix in the stage's cell space. */
	record Draw(Piece piece, Matrix4f matrix, int glow) {
	}

	/** Every piece where it is now, in cells of the model ({@code width} x {@code depth} on the floor). */
	List<Draw> frame(long now) {
		List<Draw> out = new ArrayList<>();
		float yawR = (float) Math.toRadians(yaw);
		float pitchR = (float) Math.toRadians(pitch);
		for (Part part : parts.values()) {
			float[] v = part.at(now);
			float x = v[0], y = v[1], z = v[2], turn = v[3], lift = v[4], grow = v[5];
			for (Piece piece : part.pieces) {
				Matrix4f m;
				if (piece.face) {
					// Turned to the viewer: only its place comes from the model.
					org.joml.Vector3f at = piece.local.getTranslation(new org.joml.Vector3f());
					org.joml.Vector3f scale = piece.local.getScale(new org.joml.Vector3f());
					m = new Matrix4f().translation(x + at.x, y + at.y + lift, z + at.z)
							.rotateY(-yawR).rotateX(-pitchR)
							.scale(scale.x * grow * 2F, scale.y * grow * 2F, scale.z * grow * 2F);
				} else {
					m = new Matrix4f().translate(x + 0.5F, y + lift, z + 0.5F).rotateY(turn)
							.translate(-0.5F, 0F, -0.5F)
							.translate(0.5F, 0F, 0.5F).scale(grow).translate(-0.5F, 0F, -0.5F)
							.mul(piece.local);
				}
				out.add(new Draw(piece, m, part.glow));
			}
		}
		return out;
	}
}
