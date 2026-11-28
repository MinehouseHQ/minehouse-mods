package pro.minehouse.menu.wardrobe;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.PoseStack;
import java.io.InputStreamReader;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.UVPair;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.renderer.block.dispatch.ModelState;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.metadata.animation.FrameSize;
import net.minecraft.client.resources.model.ModelBaker;
import net.minecraft.client.resources.model.cuboid.CuboidModel;
import net.minecraft.client.resources.model.cuboid.CuboidModelElement;
import net.minecraft.client.resources.model.cuboid.ItemTransforms;
import net.minecraft.client.resources.model.cuboid.FaceBakery;
import net.minecraft.client.resources.model.cuboid.UnbakedCuboidGeometry;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.util.StrictJsonParser;
import net.minecraft.world.item.ItemDisplayContext;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import org.junit.jupiter.api.Test;

class MantisFitTest {
	@Test
	void nativeCornersAndUvsMatchTheApprovedMannequinAndClearTheJacket() throws Exception {
		JsonObject source;
		try (var reader = Files.newBufferedReader(Path.of("models/elemental/mantis.bbmodel"))) {
			source = StrictJsonParser.parse(reader).getAsJsonObject();
		}
		String embedded = source.getAsJsonArray("textures").get(0).getAsJsonObject().get("source").getAsString();
		byte[] atlas;
		try (var png = getClass().getResourceAsStream("/assets/minehouse-menu/textures/item/elemental/mantis.png")) {
			assertNotNull(png);
			atlas = png.readAllBytes();
		}
		assertArrayEquals(Base64.getDecoder().decode(embedded.substring(embedded.indexOf(',') + 1)), atlas);
		var spriteId = Identifier.parse("minehouse-menu:item/elemental/mantis");
		try (var sprite = new TextureAtlasSprite(spriteId,
				new SpriteContents(spriteId, new FrameSize(128, 128), NativeImage.read(atlas)), 128, 128, 0, 0, 0) {}) {
			var material = new BakedQuad.MaterialInfo(sprite, null, null, null, null, -1, null, 0);
			for (boolean slim : new boolean[] {true, false}) {
				var model = new PlayerModel(LayerDefinition.create(PlayerModel.createMesh(CubeDeformation.NONE, slim), 64, 64).bakeRoot(), slim);
				for (boolean right : new boolean[] {true, false}) {
					String limb = right ? "right_arm" : "left_arm";
					var pose = new PoseStack();
					ElementalLimbLayer.limbFrame(model, right ? model.rightArm : model.leftArm, pose);
					var reference = sourceArm(source, right ? "left_arm" : "right_arm");
					String path = "/assets/minehouse-menu/models/elemental/mantis/" + limb + (slim ? "" : "_wide") + "/f0.json";
					try (var input = getClass().getResourceAsStream(path)) {
						assertNotNull(input, path);
						var baked = CuboidModel.fromStream(new InputStreamReader(input, StandardCharsets.UTF_8));
						var transforms = baked.transforms() == null ? ItemTransforms.NO_TRANSFORMS : baked.transforms();
						transforms.getTransform(ItemDisplayContext.FIXED).apply(false, pose.last());
						var runtime = ((UnbakedCuboidGeometry) baked.geometry()).elements();
						assertEquals(10, reference.size());
						assertEquals(10, runtime.size());
						for (int i = 0; i < reference.size(); i++) {
							var a = reference.get(i);
							var b = runtime.get(i);
							assertEquals(6, b.faces().size());
							for (Direction face : a.faces().keySet()) {
								Direction reflected = face.getAxis() == Direction.Axis.X ? face.getOpposite() : face;
								var original = quad(a, face, material);
								var worn = ElementalLimbLayer.reverseWinding(quad(b, reflected, material));
								checkCorners(pose, original, worn, right ? -1 : 1, slim ? 0 : right ? -1 : 1,
										limb + " element " + i + " face " + face);
							}
						}
					}
				}
			}
		}
	}

	private static void checkCorners(PoseStack pose, BakedQuad original, BakedQuad worn, int side, int wideOffset, String name) {
		for (int v = 0; v < 4; v++) {
			// Preview: (x-8, y+6, z-8), with Alex exported as (-X,24-Y,Z).
			var p = original.position(v);
			var expected = new Vector3f(8 - p.x() * 16 + wideOffset, 18 - p.y() * 16, p.z() * 16 - 8);
			int corner = -1;
			for (int j = 0; j < 4; j++) {
				var actual = pose.last().pose().transformPosition(worn.position(j), new Vector3f()).mul(16);
				if (actual.equals(expected, 1e-4f)) corner = j;
			}
			assertTrue(corner >= 0, name + " corner " + expected);
			assertTrue(side * expected.x() > 4.25f, "must clear the outer jacket");
			assertEquals(UVPair.unpackU(original.packedUV(v)), UVPair.unpackU(worn.packedUV(corner)), 1e-6f, name);
			assertEquals(UVPair.unpackV(original.packedUV(v)), UVPair.unpackV(worn.packedUV(corner)), 1e-6f, name);
		}
	}

	private static List<CuboidModelElement> sourceArm(JsonObject source, String group) {
		// Parse the original cubes natively; only adapt format keys and the UV grid.
		var boxes = new JsonArray();
		for (var el : source.getAsJsonArray("elements")) {
			var box = el.getAsJsonObject().deepCopy();
			if (!box.get("name").getAsString().startsWith(group + " / ")) continue;
			var angles = box.remove("rotation");
			if (angles != null) {
				var rotation = new JsonObject();
				rotation.add("origin", box.get("origin"));
				for (int axis = 0; axis < 3; axis++) {
					rotation.add(String.valueOf("xyz".charAt(axis)), angles.getAsJsonArray().get(axis));
				}
				box.add("rotation", rotation);
			}
			for (var face : box.getAsJsonObject("faces").asMap().values()) {
				face.getAsJsonObject().addProperty("texture", "#0");
				var uv = face.getAsJsonObject().getAsJsonArray("uv");
				for (int i = 0; i < 4; i++) uv.set(i, new JsonPrimitive(uv.get(i).getAsDouble() / 8));
			}
			boxes.add(box);
		}
		return ((UnbakedCuboidGeometry) CuboidModel.fromStream(new StringReader("{\"elements\":" + boxes + "}")).geometry()).elements();
	}

	private static BakedQuad quad(CuboidModelElement el, Direction side, BakedQuad.MaterialInfo material) {
		var face = el.faces().get(side);
		return FaceBakery.bakeQuad(new ModelBaker.Interner() {
			@Override public Vector3fc vector(Vector3fc vector) { return vector; }
			@Override public BakedQuad.MaterialInfo materialInfo(BakedQuad.MaterialInfo info) { return info; }
		}, el.from(), el.to(), face.uvs(), face.rotation(), material, side, new ModelState() {}, el.rotation());
	}
}
