package pro.minehouse.menu.wardrobe;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.object.equipment.ElytraModel;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.resources.model.cuboid.CuboidModel;
import net.minecraft.client.resources.model.cuboid.ItemTransform;
import net.minecraft.client.resources.model.cuboid.UnbakedCuboidGeometry;
import net.minecraft.client.resources.model.geometry.ItemQuads;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemDisplayContext;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class FlightPetFitTest {
	@Test
	void steepDiveKeepsThePetAtTheSameTorsoSocket() throws Exception {
		for (int pitch : new int[] {75, 60, 30, 0, -35}) {
			for (float fold : new float[] {.65f, 0, .35f, 1}) {
				var fit = posedFit("end_creeper", 73, true, pitch, fold, 37);
				assertVector(fit.referenceSeat(), fit.seat());
				// The pet leans with the body and turns with the heading: its up is the back's normal.
				var up = new org.joml.Quaternionf().rotationY((float) Math.toRadians(-37)).rotateX((float) Math.toRadians(pitch))
						.transform(new Vector3f(0, .56f, 0));
				assertVector(up, fit.basis().transformDirection(0, 1, 0, new Vector3f()));
			}
		}
	}

	@Test
	void packagedPshikSolesMeetTheNativeGlidingJacketAndClearBothWings() throws Exception {
		assertPerch("end_creeper", 73, true);
	}

	@Test
	void packagedAshfoxKeepsItsPerchWithItsDifferentItemOrigin() throws Exception {
		assertPerch("ashfox", 207, false);
	}

	private static void assertPerch(String pet, int frame, boolean slim) throws Exception {
		var fit = posedFit(pet, frame, slim, 0, 1, 0);
		var jacket = fit.jacket();
		float jacketTop = max(jacket, new Vector3f(0, 1, 0));
		var sole = fit.boxes().stream().flatMap(List::stream).min(java.util.Comparator.comparingDouble(v -> v.y)).orElseThrow();
		float gap = sole.y - jacketTop;
		System.out.printf(Locale.ROOT, "%s f%d neutral: signed sole-to-jacket gap %.6f, wing separation %.6f%n", pet, frame, gap, fit.wingGap());
		assertTrue(gap >= -.004f && gap <= .012f, "signed sole-to-jacket gap: " + gap);
		assertTrue(sole.x >= min(jacket, new Vector3f(1, 0, 0)) && sole.x <= max(jacket, new Vector3f(1, 0, 0))
				&& sole.z >= min(jacket, new Vector3f(0, 0, 1)) && sole.z <= max(jacket, new Vector3f(0, 0, 1)),
				"the lowest point must land on the jacket footprint: " + sole);
		assertTrue(fit.wingGap() >= -.004f, "pet cuboids must not sink into either wing: " + fit.wingGap());
		assertVector(fit.referenceSeat(), fit.seat()); // The original neutral seat must not float.
	}

	private record Fit(Matrix4f basis, Vector3f referenceSeat, Vector3f seat, List<List<Vector3f>> boxes,
			List<Vector3f> jacket, float wingGap) { }

	@Test
	void solodokFixedOriginIsAtTheJacketOnSlimAndWideDuringFlight() {
		for (boolean slim : new boolean[] {true, false}) for (int pitch : new int[] {-35, 0, 45, 75}) {
			var player = player(slim);
			var state = new State();
			state.isFallFlying = true;
			state.fallFlyingTimeInTicks = 101;
			state.bodyRot = 37;
			state.xRot = pitch;
			player.setupAnim(state);
			var pose = glidePose(pitch, 37);
			var contact = glidePose(pitch, 37);
			player.root().translateAndRotate(contact);
			player.body.translateAndRotate(contact);
			var expected = contact.last().pose().transformPosition(0, 8f / 16, 2.31f / 16, new Vector3f());
			var item = new ItemStackRenderState();
			item.newLayer().setItemTransform(ItemTransform.NO_TRANSFORM);
			state.mount = new FlightPetLayer.Mount(42, item, Identifier.parse("minehouse-pet-flight:solodok"), 1, 1, 1);
			// This asset is baked with its planted feet at y=8, the actual FIXED item pivot.
			var foot = submit(player, state, pose).transformPosition(.5f, .5f, .5f, new Vector3f());
			assertTrue(expected.distance(foot) < .012f, "Solodok is detached from the jacket by " + expected.distance(foot));
		}
	}

	private static Fit posedFit(String pet, int frame, boolean slim, int pitch, float fold, int yaw) throws Exception {
		var player = player(slim);
		var state = new State();
		state.isFallFlying = true;
		state.showJacket = true;
		state.fallFlyingTimeInTicks = 101;
		state.xRot = pitch;
		state.bodyRot = yaw;
		// ElytraAnimationState interpolates between these wing angles as downward velocity changes.
		state.elytraRotX = (float) Math.toRadians(15 + 5 * fold);
		state.elytraRotZ = (float) Math.toRadians(-15 - 75 * fold);
		player.setupAnim(state);
		var avatar = glidePose(pitch, yaw);
		var jacketPose = glidePose(pitch, yaw);
		player.root().translateAndRotate(jacketPose);
		player.body.translateAndRotate(jacketPose);
		var referenceSeat = jacketPose.last().pose().transformPosition(0, 8f / 16, 2.31f / 16, new Vector3f());
		var jacket = partBoxes(player.jacket, jacketPose).getFirst();
		var wings = new ElytraModel(ElytraModel.createLayer().bakeRoot());
		wings.setupAnim(state);
		var wingsPose = glidePose(pitch, yaw);
		wingsPose.translate(0, 0, .125f); // native WingsLayer puts the equipment 2 px behind the torso
		var wingBoxes = partBoxes(wings.root(), wingsPose);
		assertEquals(2, wingBoxes.size());

		CuboidModel packaged;
		try (var in = FlightPetFitTest.class.getResourceAsStream(pet + "-f" + frame + ".json")) {
			assertNotNull(in);
			packaged = CuboidModel.fromStream(new InputStreamReader(in, StandardCharsets.UTF_8));
		}
		var fixed = packaged.transforms() == null ? ItemTransform.NO_TRANSFORM : packaged.transforms().fixed();
		var item = new ItemStackRenderState();
		var itemLayer = item.newLayer();
		itemLayer.setItemTransform(fixed);
		var rawBoxes = ((UnbakedCuboidGeometry) packaged.geometry()).elements().stream().map(element -> {
			var corners = new ArrayList<Vector3f>();
			var from = element.from();
			var to = element.to();
			for (int i = 0; i < 8; i++) {
				var vertex = new Vector3f((i & 1) == 0 ? from.x() : to.x(), (i & 2) == 0 ? from.y() : to.y(),
						(i & 4) == 0 ? from.z() : to.z()).div(16);
				var rotation = element.rotation();
				if (rotation != null) rotation.transform().transformPosition(vertex.sub(rotation.origin())).add(rotation.origin());
				corners.add(vertex);
			}
			return corners;
		}).toList();
		var vertices = rawBoxes.stream().flatMap(List::stream).toArray(Vector3fc[]::new);
		itemLayer.setExtents(() -> vertices);
		state.mount = new FlightPetLayer.Mount(42, item, Identifier.parse("minehouse-pet-flight:" + pet));
		var basis = submit(new FlightPetLayer(() -> player), state, avatar);
		var boxes = rawBoxes.stream().map(box -> box.stream().map(v -> basis.transformPosition(v, new Vector3f())).toList()).toList();
		var seat = basis.transformPosition(.5f, slim ? 0 : .5f, .5f, new Vector3f());
		float wingGap = Float.POSITIVE_INFINITY;
		for (var box : boxes) {
			for (var wing : wingBoxes) wingGap = Math.min(wingGap, separation(box, wing));
		}
		return new Fit(basis, referenceSeat, seat, boxes, jacket, wingGap);
	}

	@Test
	void bankAndTorsoPoseMoveThePivotWithoutTiltingThePetOrLiftingItsSolesToBreathe() {
		for (boolean slim : new boolean[] {true, false}) {
			var player = player(slim);
			var state = new State();
			var item = new ItemStackRenderState();
			item.newLayer();
			var id = Identifier.parse("minehouse-pet-flight:end_creeper");
			state.mount = new FlightPetLayer.Mount(42, item, id);
			var avatar = glidePose();
			var neutral = submit(player, state, avatar);
			var sole = new Vector3f(.5f, 0, .5f); // authored coordinates for the seat origin
			var localSeat = avatar.last().pose().invert(new Matrix4f()).transformPosition(neutral.transformPosition(sole, new Vector3f()));

			avatar.rotateDegrees(Axis.YP, 37);
			player.root().setPos(2, 3, -4);
			player.root().setRotation(-.2f, .65f, .1f);
			player.root().xScale = player.root().yScale = player.root().zScale = 1.2f;
			player.body.setPos(-3, 1, 2);
			player.body.setRotation(.4f, -.32f, .48f);
			player.head.setRotation(-1.1f, .97f, .21f);
			var before = new Matrix4f(avatar.last().pose());
			var banked = submit(player, state, avatar);
			avatar.pushPose();
			player.root().translateAndRotate(avatar);
			player.body.translateAndRotate(avatar);
			var expectedSeat = avatar.last().pose().transformPosition(localSeat, new Vector3f());
			avatar.popPose();
			assertVector(expectedSeat, banked.transformPosition(sole, new Vector3f()));
			assertTrue(neutral.transformPosition(sole, new Vector3f()).distance(expectedSeat) > .05f);

			state.mount = new FlightPetLayer.Mount(42, item, id, 1.025f, 1.0125f);
			var breathing = submit(player, state, avatar);
			assertVector(expectedSeat, breathing.transformPosition(sole, new Vector3f()));
			// FIXED's half-turn reverses the pet's X/Z, not Y. These axes don't follow the bank.
			float scale = .56f * 1.2f;
			assertVector(new Vector3f(-scale * 1.025f, 0, 0), breathing.transformDirection(1, 0, 0, new Vector3f()));
			assertVector(new Vector3f(0, scale, 0), breathing.transformDirection(0, 1, 0, new Vector3f()));
			assertVector(new Vector3f(0, 0, -scale * 1.0125f), breathing.transformDirection(0, 0, 1, new Vector3f()));
			assertEquals(before, avatar.last().pose());
		}
	}

	static PlayerModel player(boolean slim) {
		return new PlayerModel(LayerDefinition.create(PlayerModel.createMesh(CubeDeformation.NONE, slim), 64, 64).bakeRoot(), slim);
	}

	private static PoseStack glidePose() {
		return glidePose(0, 0);
	}

	private static PoseStack glidePose(int pitch, int yaw) {
		// 26.3 AvatarRenderer.setupRotations / LivingEntityRenderer.submit, settled glide.
		var pose = new PoseStack();
		pose.rotateDegrees(Axis.YP, 180 - yaw);
		pose.rotateDegrees(Axis.XP, -90 - pitch);
		pose.scale(-1, -1, 1);
		pose.scale(15 / 16f, 15 / 16f, 15 / 16f);
		pose.translate(0, -1.501f, 0);
		return pose;
	}

	private static Matrix4f submit(PlayerModel player, State state, PoseStack pose) {
		return submit(new FlightPetLayer(() -> player), state, pose);
	}

	private static Matrix4f submit(FlightPetLayer layer, State state, PoseStack pose) {
		var output = new ArrayList<Matrix4f>();
		layer.submit(pose, new SubmitNodeStorage() {
			@Override public void submitItem(PoseStack stack, ItemDisplayContext context, int light, int overlay,
					int outline, int[] tints, ItemQuads quads, ItemStackRenderState.FoilType foil) {
				output.add(new Matrix4f(stack.last().pose()));
			}
		}, 0, state, 0, 0);
		assertEquals(1, output.size());
		return output.getFirst();
	}

	private static List<List<Vector3f>> partBoxes(ModelPart part, PoseStack pose) {
		var boxes = new ArrayList<List<Vector3f>>();
		part.visit(pose, (p, name, i, cube) -> {
			var corners = new ArrayList<Vector3f>();
			for (var face : cube.polygons) for (var v : face.vertices()) {
				corners.add(p.pose().transformPosition(v.worldX(), v.worldY(), v.worldZ(), new Vector3f()));
			}
			boxes.add(corners);
		});
		return boxes;
	}

	// Signed gap on the face normals and edge cross-products of each pair of posed cuboids.
	private static float separation(List<Vector3f> box, List<Vector3f> wing) {
		var a = List.of(edge(box, 0, 1), edge(box, 0, 2), edge(box, 0, 4));
		// Each native face contributes two adjacent edges. Collect three orthogonal directions.
		var b = new ArrayList<Vector3f>(3);
		for (int i = 0; i < wing.size(); i += 4) for (int j = 0; j < 2; j++) {
			var axis = edge(wing, i + j, i + j + 1);
			if (b.stream().noneMatch(prior -> Math.abs(prior.dot(axis)) > .9999f)) b.add(axis);
		}
		assertEquals(3, b.size());
		var axes = new ArrayList<Vector3f>();
		for (var edges : List.of(a, b)) for (int i = 0; i < 3; i++) axes.add(edges.get(i).cross(edges.get((i + 1) % 3), new Vector3f()));
		for (var u : a) for (var v : b) axes.add(u.cross(v, new Vector3f()));
		float gap = Float.NEGATIVE_INFINITY;
		for (var axis : axes) if (axis.lengthSquared() > 1e-10f) {
			axis.normalize();
			gap = Math.max(gap, Math.max(min(box, axis) - max(wing, axis), min(wing, axis) - max(box, axis)));
		}
		return gap;
	}

	private static Vector3f edge(List<Vector3f> vertices, int i, int j) {
		return vertices.get(i).sub(vertices.get(j), new Vector3f()).normalize();
	}

	private static float min(List<Vector3f> vertices, Vector3f axis) {
		return (float) vertices.stream().mapToDouble(axis::dot).min().orElseThrow();
	}

	private static float max(List<Vector3f> vertices, Vector3f axis) {
		return (float) vertices.stream().mapToDouble(axis::dot).max().orElseThrow();
	}

	private static void assertVector(Vector3f expected, Vector3f actual) {
		assertTrue(expected.distance(actual) < 1e-5f, () -> "expected " + expected + ", got " + actual);
	}

	static final class State extends AvatarRenderState {
		FlightPetLayer.Mount mount;
		@Override @SuppressWarnings("unchecked") public <T> T getData(RenderStateDataKey<T> key) {
			return key == FlightPetLayer.MOUNT ? (T) mount : null;
		}
	}
}
