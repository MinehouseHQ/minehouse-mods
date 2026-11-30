package pro.minehouse.menu.wardrobe;

import java.util.ArrayList;
import java.util.List;

import com.mojang.blaze3d.vertex.PoseStack;
import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.entity.state.ItemDisplayEntityRenderState;
import net.minecraft.client.renderer.entity.state.TextDisplayEntityRenderState;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.resources.model.geometry.ItemQuads;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemDisplayContext;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class FlightPetSubmissionsTest {
	@Test
	void lateAvatarCancellationDrainsOnlyItsNativeFallbackWithTheOriginalPose() {
		var local = avatar(42);
		var remote = avatar(43);
		var localDisplay = new DisplayState(42);
		var remoteDisplay = new DisplayState(43);
		var unrelatedDisplay = new DisplayState(44);
		var nameplate = new TextDisplayEntityRenderState();
		var visible = List.<EntityRenderState>of(localDisplay, remote, remoteDisplay, local, nameplate, unrelatedDisplay);
		var calls = new ArrayList<String>();
		var pose = new PoseStack();
		var collector = collector(calls);

		FlightPetSubmissions.submitEntities(visible, collector, () -> {
			for (var entity : visible) {
				FlightPetSubmissions.submitEntity(entity, pose, collector, saved -> {
					if (entity == local) return; // Punchy Moves cancels the actual dispatcher call.
					if (entity == remote) layer().submit(saved, collector, 0, remote, 0, 0);
					if (entity == localDisplay) calls.add("fallback@" + saved.last().pose().m30());
					if (entity == remoteDisplay) fail("remote torso already submitted its pet");
					if (entity == nameplate) calls.add("nameplate");
					if (entity == unrelatedDisplay) calls.add("unrelated display");
				});
				pose.translate(1, 0, 0); // LevelRenderer reuses its PoseStack between calls.
			}
			assertEquals(List.of("layer", "nameplate", "unrelated display"), calls);
		});
		assertEquals(List.of("layer", "nameplate", "unrelated display", "fallback@0.0"), calls);
	}

	@Test
	void nativeDisplayBeforeAVisibleAvatarIsStillDeduplicated() {
		var avatar = avatar(42);
		var display = new DisplayState(42);
		var calls = new ArrayList<String>();
		var pose = new PoseStack();
		var collector = collector(calls);
		FlightPetSubmissions.submitEntities(List.of(display, avatar), collector, () -> {
			FlightPetSubmissions.submitEntity(display, pose, collector, saved -> fail("native duplicate"));
			layer().submit(pose, collector, 0, avatar, 0, 0);
		});
		assertEquals(List.of("layer"), calls);
	}

	@Test
	void firstPersonWithoutTheAvatarSubmitsTheNativeDisplayImmediatelyOnTheNextPass() {
		var avatar = avatar(42);
		var display = new DisplayState(42);
		var calls = new ArrayList<String>();
		var pose = new PoseStack();
		var collector = collector(calls);
		FlightPetSubmissions.submitEntities(List.of(avatar), collector, () -> layer().submit(pose, collector, 0, avatar, 0, 0));
		FlightPetSubmissions.submitEntities(List.of(display), collector, () -> {
			FlightPetSubmissions.submitEntity(display, pose, collector, saved -> calls.add("first-person fallback"));
			assertEquals(List.of("layer", "first-person fallback"), calls);
		});
	}

	private static FlightPetLayer layer() {
		var model = FlightPetFitTest.player(true);
		return new FlightPetLayer(() -> model);
	}

	private static FlightPetFitTest.State avatar(int id) {
		var state = new FlightPetFitTest.State();
		var item = new ItemStackRenderState();
		item.newLayer();
		state.mount = new FlightPetLayer.Mount(id, item, Identifier.parse("minehouse-pet-flight:end_creeper"));
		return state;
	}

	private static SubmitNodeStorage collector(List<String> calls) {
		return new SubmitNodeStorage() {
			@Override public void submitItem(PoseStack pose, ItemDisplayContext context, int light, int overlay,
					int outline, int[] tints, ItemQuads quads, ItemStackRenderState.FoilType foil) {
				calls.add("layer");
			}
		};
	}

	private static final class DisplayState extends ItemDisplayEntityRenderState {
		private final int id;

		DisplayState(int id) {
			this.id = id;
		}

		@Override @SuppressWarnings("unchecked") public <T> T getData(RenderStateDataKey<T> key) {
			return key == FlightPetLayer.NATIVE_DISPLAY ? (T) Integer.valueOf(id) : null;
		}
	}
}
