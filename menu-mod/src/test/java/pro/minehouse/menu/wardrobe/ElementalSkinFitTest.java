package pro.minehouse.menu.wardrobe;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.vertex.PoseStack;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.world.entity.HumanoidArm;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

class ElementalSkinFitTest {
	@Test
	void clearsOpaqueSleevesUsingPhysicalArmAndWidth() {
		// Measured from the actual 1.11.3 and 1.11.4 MeshHelper + OffsetProvider.
		checkArm(true, 1.15f, 2.29885f, 1.15115f, 2.3f);
		checkArm(false, 1.15f, 3.4477f, 1.1523f, 2.3f);
		checkArm(true, 1.18f, 2.35882f, 1.18118f, 2.36f);
		checkArm(false, 1.18f, 3.53764f, 1.18236f, 2.36f);
	}

	private static void checkArm(boolean slim, float voxelScale, float outside, float inside, float depth) {
		for (var side : HumanoidArm.values()) {
			float sign = side == HumanoidArm.RIGHT ? -1 : 1;
			var pose = new PoseStack();
			ElementalSkinFit.arm(pose, side, slim, voxelScale);
			for (var theme : List.of("ember", "rime", "end")) {
				String name = side == HumanoidArm.RIGHT ? "right_arm" : "left_arm";
				float[][] bounds = element(theme, name + (slim ? "" : "_wide"), name + "_surface");
				var out = pos(pose, bounds[sign < 0 ? 0 : 1]);
				var in = pos(pose, bounds[sign < 0 ? 1 : 0]);
				assertTrue(out.x * sign > outside + .02f, "outer " + name + " " + out);
				assertTrue(in.x * -sign > inside + .02f, "inner " + name + " " + in);
				assertTrue(out.z * in.z < 0 && Math.abs(out.z) > depth + .02f && Math.abs(in.z) > depth + .02f);
				assertEquals(bounds[0][1] - 8, pos(pose, bounds[0]).y, 1e-5f, "palm does not slide");
			}
		}
	}

	@Test
	void exportedInwardLegPanelsClearVolumetricPants() {
		for (var side : HumanoidArm.values()) {
			boolean right = side == HumanoidArm.RIGHT;
			float outward = right ? -1 : 1;
			int innerEdge = right ? 1 : 0;
			String part = right ? "right_leg" : "left_leg";
			String face = right ? "east" : "west";
			for (var theme : List.of("ember", "rime", "end")) {
				for (int frame = 0; frame < 96; frame++) {
					String model = theme + "/" + part + "/f" + frame;
					var boxes = elements(model);
					var panel = element(boxes, part + "_inside");
					assertTrue(panel.getAsJsonObject("faces").has(face), model + ": missing inward " + face + " face");
					assertFalse(panel.has("rotation"), model + ": expected a planar, axis-aligned panel");
					float[] inner = corner(panel, innerEdge);
					var surface = element(boxes, part + "_surface");
					float[] sole = corner(element(boxes, part + "_sole"), 0);
					for (float voxelScale : new float[] {1.15f, 1.2f}) {
						float pants = 2 * voxelScale; // centered 4 px 3D Skin Layers leg mesh, scaled in X/Z
						var pose = new PoseStack();
						ElementalSkinFit.leg(pose, side, voxelScale);
						float clearance = -outward * pos(pose, inner).x - pants;
						assertTrue(clearance > .02f && clearance < .08f,
								model + " " + face + " at scale " + voxelScale + ": clearance " + clearance);
						assertTrue(outward * pos(pose, corner(surface, 1 - innerEdge)).x > pants + .02f, model);
						assertTrue(pos(pose, corner(surface, 0)).z < -pants - .02f
								&& pos(pose, corner(surface, 1)).z > pants + .02f, model);
						assertEquals(sole[1] - 8, pos(pose, sole).y, 1e-5f, model + ": sole height");
					}
				}
			}
		}
	}

	@Test
	void absentModAndDisabledShellsKeepOriginalPose() {
		for (boolean slim : new boolean[] {true, false}) {
			var model = new PlayerModel(LayerDefinition.create(PlayerModel.createMesh(CubeDeformation.NONE, slim), 64, 64).bakeRoot(), slim);
			assertEquals(0f, ElementalSkinFit.activeScale(model.rightSleeve, true), "plain vanilla sleeve is not a voxel layer");
			model.leftPants.visible = false;
			assertEquals(0f, ElementalSkinFit.activeScale(model.leftPants, false));
			var pose = new PoseStack();
			ElementalSkinFit.arm(pose, HumanoidArm.LEFT, slim, 0f);
			ElementalSkinFit.leg(pose, HumanoidArm.RIGHT, 0f);
			assertTrue(pose.last().pose().equals(new PoseStack().last().pose(), 0f));
		}
	}

	private static Vector3f pos(PoseStack pose, float[] xyz) {
		return pose.last().pose().transformPosition((xyz[0] - 8)/16, (xyz[1] - 8)/16, (xyz[2] - 8)/16, new Vector3f()).mul(16);
	}

	private static float[][] element(String theme, String part, String name) {
		var box = element(elements(theme + "/" + part + "/f0"), name);
		return new float[][] {corner(box, 0), corner(box, 1)};
	}

	private static float[] corner(JsonObject box, int edge) {
		var xyz = box.getAsJsonArray(edge == 0 ? "from" : "to");
		return new float[] {xyz.get(0).getAsFloat(), xyz.get(1).getAsFloat(), xyz.get(2).getAsFloat()};
	}

	private static JsonArray elements(String model) {
		var resource = ElementalSkinFitTest.class.getResourceAsStream("/assets/minehouse-menu/models/elemental/" + model + ".json");
		assertNotNull(resource, model);
		try (var in = new InputStreamReader(resource, StandardCharsets.UTF_8)) {
			return JsonParser.parseReader(in).getAsJsonObject().getAsJsonArray("elements");
		} catch (java.io.IOException e) { throw new AssertionError(e); }
	}

	private static JsonObject element(JsonArray boxes, String name) {
		for (var entry : boxes) {
			var box = entry.getAsJsonObject();
			if (name.equals(box.get("name").getAsString())) return box;
		}
		return fail("Missing " + name);
	}
}
