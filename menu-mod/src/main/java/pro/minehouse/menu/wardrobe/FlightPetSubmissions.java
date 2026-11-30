package pro.minehouse.menu.wardrobe;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.entity.state.ItemDisplayEntityRenderState;

/** Resolves the native fallback within one level entity submission pass, not at extraction. */
public final class FlightPetSubmissions {
	private static final ThreadLocal<Pass> CURRENT = new ThreadLocal<>();

	private FlightPetSubmissions() {}

	public static void submitEntities(List<EntityRenderState> states, SubmitNodeCollector collector, Runnable submit) {
		var previous = CURRENT.get();
		Pass pass = null;
		for (var state : states) {
			if (state instanceof AvatarRenderState avatar && avatar.getData(FlightPetLayer.MOUNT) instanceof FlightPetLayer.Mount mount) {
				if (pass == null) pass = new Pass(collector);
				pass.candidates.add(mount.displayId());
			}
		}
		// A first-person/culling pass may not contain the wearer at all. Nested passes must not use
		// their caller's candidates, even when they have none of their own.
		CURRENT.set(pass);
		try {
			submit.run();
			if (pass != null) {
				for (var nativeDisplay : pass.pending) {
					if (!pass.submitted.contains(nativeDisplay.id())) nativeDisplay.submit().run();
				}
			}
		} finally {
			if (previous == null) CURRENT.remove();
			else CURRENT.set(previous);
		}
	}

	@FunctionalInterface
	public interface EntitySubmit {
		void run(PoseStack pose);
	}

	/** Your own flight pet sits on your back, behind the first-person camera: drawn, it is a blur in your face. */
	private static boolean ownFirstPerson(int displayId) {
		var mc = net.minecraft.client.Minecraft.getInstance();
		return mc != null && mc.level != null && mc.player != null && mc.getCameraEntity() == mc.player
				&& mc.options.getCameraType().isFirstPerson()
				&& mc.level.getEntity(displayId) instanceof net.minecraft.world.entity.Display display
				&& display.getVehicle() == mc.player;
	}

	public static void submitEntity(EntityRenderState state, PoseStack pose, SubmitNodeCollector collector, EntitySubmit submit) {
		if (state instanceof ItemDisplayEntityRenderState && state.getData(FlightPetLayer.NATIVE_DISPLAY) instanceof Integer own
				&& ownFirstPerson(own)) return;
		var pass = CURRENT.get();
		if (pass != null && pass.collector == collector && state instanceof ItemDisplayEntityRenderState) {
			Integer id = state.getData(FlightPetLayer.NATIVE_DISPLAY);
			if (id != null && pass.candidates.contains(id)) {
				// The caller reuses its pose. Snapshot it at the original dispatcher call site.
				var saved = new PoseStack();
				saved.last().set(pose.last());
				pass.pending.add(new NativeDisplay(id, () -> submit.run(saved)));
				return;
			}
		}
		submit.run(pose);
	}

	static void layerSubmitted(SubmitNodeCollector collector, int id) {
		var pass = CURRENT.get();
		if (pass != null && pass.collector == collector && pass.candidates.contains(id)) pass.submitted.add(id);
	}

	private record NativeDisplay(int id, Runnable submit) {}

	private static final class Pass {
		final SubmitNodeCollector collector;
		final Set<Integer> candidates = new HashSet<>();
		final Set<Integer> submitted = new HashSet<>();
		final List<NativeDisplay> pending = new ArrayList<>();

		Pass(SubmitNodeCollector collector) {
			this.collector = collector;
		}
	}
}
