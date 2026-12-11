package pro.minehouse.menu.wardrobe;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.resources.Identifier;
import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.PlayerModelType;
import net.minecraft.world.entity.player.PlayerSkin;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

class ElementalLimbLayerTest {
	@Test
	void bindsEveryItemToItsOwnPosedLimb() {
		for (boolean slim : new boolean[] {true, false}) {
			PlayerModel model = new PlayerModel(LayerDefinition.create(PlayerModel.createMesh(CubeDeformation.NONE, slim), 64, 64).bakeRoot(), slim);
			AvatarRenderState state = new AvatarRenderState();
			state.pose = Pose.CROUCHING;
			state.isCrouching = true;
			state.walkAnimationPos = 2.1f;
			state.walkAnimationSpeed = 0.6f;
			model.setupAnim(state);
			model.root().yRot = 0.27f;
			model.body.zRot = 0.41f; // limbs are siblings of the body, not its children
			var parts = new net.minecraft.client.model.geom.ModelPart[] { model.rightArm, model.leftArm, model.rightLeg, model.leftLeg };
			var names = new String[] { "right_arm", "left_arm", "right_leg", "left_leg" };
			var limbs = ElementalLimbLayer.Limb.values();
			for (int i = 0; i < parts.length; i++) {
				var limb = limbs[i];
				assertSame(parts[i], limb.part(model));
				String suffix = !slim && i < 2 ? "_wide" : "";
				assertEquals(Identifier.parse("minehouse-menu:elemental/ember/" + names[i] + suffix + "/f95"),
						limb.itemId("ember", slim, 95));
				PoseStack expected = new PoseStack();
				model.root().translateAndRotate(expected);
				parts[i].translateAndRotate(expected);
				PoseStack actual = new PoseStack();
				ElementalLimbLayer.limbFrame(model, parts[i], actual);
				// Center, outward/front directions and distal point in item-local blocks.
				for (var v : new Vector3f[] {new Vector3f(), new Vector3f(2 / 16f, 0, -2 / 16f), new Vector3f(0, -10 / 16f, 0)}) {
					var a = actual.last().pose().transformPosition(new Vector3f(v));
					var b = expected.last().pose().transformPosition(v.x, -v.y, v.z, new Vector3f());
					assertTrue(a.equals(b, 1e-6f), limb + ": " + a + " != " + b);
				}
			}
		}
	}

	@Test
	void mantisResolvesOnlyItsTwoStaticArmsAtAnyLoopPhase() {
		assertEquals("mantis", ElementalLimbLayer.kind("afterlife_mantis"));
		for (boolean slim : new boolean[] {true, false}) {
			String suffix = slim ? "" : "_wide";
			var expected = List.of("right_arm", "left_arm").stream()
					.map(arm -> Identifier.parse("minehouse-menu:elemental/mantis/" + arm + suffix + "/f0")).toList();
			for (int frame : new int[] {0, 23, 95}) {
				var ids = new ArrayList<Identifier>();
				var pair = ElementalLimbLayer.resolve("mantis", slim, frame, id -> {
					ids.add(id);
					var out = new ItemStackRenderState();
					out.newLayer();
					return out;
				});
				assertEquals(expected, ids);
				assertEquals(List.of(ElementalLimbLayer.Limb.RIGHT_ARM, ElementalLimbLayer.Limb.LEFT_ARM),
						pair.stream().map(ElementalLimbLayer.LimbModel::limb).toList());
			}
		}
	}

	@Test
	void missingMantisArmSuppressesTheEntirePair() {
		assertNull(ElementalLimbLayer.resolve("mantis", true, 23, id -> {
			if (id.getPath().contains("left_arm")) return null;
			var out = new ItemStackRenderState();
			out.newLayer();
			return out;
		}));
	}

	@Test
	void mantisSubmitsAtTheTwoIndependentlyPosedArms() {
		boolean slim = true;
		var model = new PlayerModel(LayerDefinition.create(PlayerModel.createMesh(CubeDeformation.NONE, slim), 64, 64).bakeRoot(), slim);
		var drew = new EnumMap<ElementalLimbLayer.Limb, Matrix4f>(ElementalLimbLayer.Limb.class);
		var state = new AvatarRenderState() {
			@Override @SuppressWarnings("unchecked")
			public <T> T getData(RenderStateDataKey<T> key) {
				assertSame(ElementalLimbLayer.MODELS, key);
				return (T) ElementalLimbLayer.resolve("mantis", slim, 23, id -> {
					var side = id.getPath().contains("right_arm") ? ElementalLimbLayer.Limb.RIGHT_ARM : ElementalLimbLayer.Limb.LEFT_ARM;
					var out = new ItemStackRenderState() {
						@Override public void submit(PoseStack poses, SubmitNodeCollector nodes, int light, int overlay, int outline) {
							assertNull(drew.put(side, new Matrix4f(poses.last().pose())), "arm submitted twice");
						}
					};
					out.newLayer();
					return out;
				});
			}
		};
		state.pose = Pose.CROUCHING;
		state.isCrouching = true;
		state.walkAnimationPos = 2.1f;
		state.walkAnimationSpeed = 0.6f;
		model.setupAnim(state);
		model.root().yRot = 0.27f;
		model.rightArm.xRot -= 0.9f;
		model.leftArm.zRot += 0.3f;
		new ElementalLimbLayer(() -> model).submit(new PoseStack(), null, 0, state, 0, 0);
		assertEquals(2, drew.size());
		for (var side : List.of(ElementalLimbLayer.Limb.RIGHT_ARM, ElementalLimbLayer.Limb.LEFT_ARM)) {
			var expected = new PoseStack();
			model.root().translateAndRotate(expected);
			(side == ElementalLimbLayer.Limb.RIGHT_ARM ? model.rightArm : model.leftArm).translateAndRotate(expected);
			expected.scale(1, -1, 1);
			assertEquals(expected.last().pose(), drew.get(side));
		}
	}

	@Test
	void allAnimatedElementalsAreEligibleForTrails() {
		assertNull(ElementalLimbLayer.animatedKind("afterlife_mantis"));
		for (String theme : List.of("ember", "rime", "end", "magma", "wind")) {
			assertEquals(theme, ElementalLimbLayer.animatedKind("elemental_" + theme));
		}
	}

	@Test
	void nativeThemesResolveBothLegsAndOnlyWindHasATorso() {
		for (String kind : List.of("magma", "wind")) {
			for (boolean slim : new boolean[] {true, false}) {
				var ids = new ArrayList<Identifier>();
				int loop = kind.equals("wind") ? 20 : 48, samples = kind.equals("wind") ? 3 : 2;
				int frame = ElementalLimbLayer.renderFrame(kind, loop - 1, .99f);
				assertEquals(loop * samples - 1, frame);
				assertEquals(0, ElementalLimbLayer.renderFrame(kind, loop, 0));
				assertEquals(samples + 1, ElementalLimbLayer.renderFrame(kind, 1, .5f));
				var models = ElementalLimbLayer.resolve(kind, slim, frame, id -> {
					ids.add(id);
					var out = new ItemStackRenderState();
					out.newLayer();
					return out;
				});
				assertNotNull(models);
				String suffix = slim ? "" : "_wide";
				var parts = new ArrayList<>(List.of("right_arm" + suffix, "left_arm" + suffix, "right_leg", "left_leg"));
				if (kind.equals("wind")) parts.add("body" + suffix);
				assertEquals(parts.stream().map(part -> Identifier.parse("minehouse-menu:elemental/" + kind + "/" + part + "/f" + frame)).toList(), ids);
			}
		}
	}

	@Test
	void windSubmitsEachPosedPartWithThePositiveDeterminantDemoMount() {
		boolean slim = true;
		var model = new PlayerModel(LayerDefinition.create(PlayerModel.createMesh(CubeDeformation.NONE, slim), 64, 64).bakeRoot(), slim);
		var drawn = new ArrayList<Matrix4f>();
		var attachments = ElementalLimbLayer.resolve("wind", slim, 3, id -> {
			var out = new ItemStackRenderState() {
				@Override public void submit(PoseStack poses, SubmitNodeCollector nodes, int light, int overlay, int outline) {
					drawn.add(new Matrix4f(poses.last().pose()));
				}
			};
			out.newLayer();
			return out;
		});
		var state = new AvatarRenderState() {
			@Override @SuppressWarnings("unchecked")
			public <T> T getData(RenderStateDataKey<T> key) {
				return (T) attachments;
			}
		};
		state.skin = PlayerSkin.insecure(null, null, null, PlayerModelType.SLIM);
		state.pose = Pose.CROUCHING;
		state.isCrouching = true;
		state.walkAnimationPos = 2.1f;
		state.walkAnimationSpeed = 0.6f;
		model.setupAnim(state);
		model.root().yRot = .27f;
		model.body.zRot = .41f;
		new ElementalLimbLayer(() -> model).submit(new PoseStack(), null, 0, state, 0, 0);
		var parts = List.of(model.rightArm, model.leftArm, model.rightLeg, model.leftLeg, model.body);
		assertEquals(parts.size(), drawn.size());
		for (int i = 0; i < parts.size(); i++) {
			var expected = new PoseStack();
			model.root().translateAndRotate(expected);
			parts.get(i).translateAndRotate(expected);
			var point = new Vector3f(.08f, -.32f, .16f);
			var actual = drawn.get(i).transformPosition(new Vector3f(point));
			assertTrue(actual.equals(expected.last().pose().transformPosition(point.x, -point.y, -point.z, new Vector3f()), 1e-6f));
			assertTrue(drawn.get(i).determinant() > 0, "native model winding must not be reversed");
		}
	}

	@Test
	void resolvesAllFourPartsOrDrawsNothing() {
		var ids = new java.util.ArrayList<Identifier>();
		var partModels = ElementalLimbLayer.resolve("rime", false, 23, id -> {
			ids.add(id);
			var out = new ItemStackRenderState();
			out.newLayer();
			return out;
		});
		assertEquals(java.util.List.of("right_arm_wide", "left_arm_wide", "right_leg", "left_leg").stream()
				.map(part -> Identifier.parse("minehouse-menu:elemental/rime/" + part + "/f23")).toList(), ids);
		assertEquals(4, partModels.size());
		assertNull(ElementalLimbLayer.resolve("end", true, 20, id -> {
			var out = new ItemStackRenderState();
			if (!id.getPath().contains("left_leg")) out.newLayer();
			return out;
		}));
		assertNull(ElementalLimbLayer.resolve("end", true, 96, id -> fail("no such End frame")));
		assertNull(ElementalLimbLayer.resolve("ember", true, 288, id -> fail("no such Ember frame")));
	}
}
