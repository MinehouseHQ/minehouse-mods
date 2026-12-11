package pro.minehouse.menu.wardrobe;

import com.mojang.blaze3d.vertex.PoseStack;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.world.entity.HumanoidArm;
import pro.minehouse.menu.MinehouseMenu;

/** Fits the authored limb art around the optional voxel skin shell, in the posed limb's local axes. */
final class ElementalSkinFit {
	private static final float CLEARANCE = .05f; // skin pixels; leave enough room to avoid coplanar faces
	private static final float DEPTH = 2.28f;
	private static final float ARM_IN = 1.28f;
	private static final float LEG_OUT = 2.38f;
	private static final float LEG_IN = 1.944f;

	private ElementalSkinFit() {}

	static float activeScale(ModelPart shell, boolean firstPerson) {
		if (shell == null || !shell.visible) return 0;
		var access = SkinLayers.ACCESS;
		return access == null ? 0 : access.scale(shell, firstPerson);
	}

	// Magma and Wind art stands NATIVE_CLEAR pixels further from the limb on the outer sides (the inner
	// panels already clear the second layer), so the fit starts from those extents.
	static final float NATIVE_CLEAR = .22f;

	static void arm(PoseStack pose, HumanoidArm side, boolean slim, float voxelScale) {
		arm(pose, side, slim, voxelScale, false);
	}

	static void arm(PoseStack pose, HumanoidArm side, boolean slim, float voxelScale, boolean nativeArt) {
		if (!(voxelScale > 0)) return;
		float halfWidth = slim ? 1.5f : 2f;
		float offset = slim ? .499f : .998f; // 3D Skin Layers OffsetProvider, relative to the arm pivot
		float outside = (slim ? 2.28f : 3.28f) + (nativeArt ? NATIVE_CLEAR : 0);
		fit(pose, side, outside, ARM_IN,
				Math.max(0, (halfWidth + offset) * voxelScale + CLEARANCE - outside),
				Math.max(0, (halfWidth - offset) * voxelScale + CLEARANCE - ARM_IN), voxelScale,
				DEPTH + (nativeArt ? NATIVE_CLEAR : 0));
	}

	static void leg(PoseStack pose, HumanoidArm side, float voxelScale) {
		leg(pose, side, voxelScale, false);
	}

	static void leg(PoseStack pose, HumanoidArm side, float voxelScale, boolean nativeArt) {
		if (!(voxelScale > 0)) return;
		// The centered voxel pants already overlap at rest at the default scale. Fit both faces
		// in leg-local space so the inward panel clears its own pants as the legs separate in motion.
		float pants = 2 * voxelScale + CLEARANCE;
		float out = LEG_OUT + (nativeArt ? NATIVE_CLEAR : 0), in = nativeArt ? 2.3f : LEG_IN;
		fit(pose, side, out, in, Math.max(0, pants - out), Math.max(0, pants - in), voxelScale,
				DEPTH + (nativeArt ? NATIVE_CLEAR : 0));
	}

	private static void fit(PoseStack pose, HumanoidArm side, float outside, float inside,
			float extraOutside, float extraInside, float voxelScale, float depth) {
		float sign = side == HumanoidArm.RIGHT ? -1 : 1;
		float extraWidth = (extraOutside + extraInside) / (outside + inside);
		// Anchor each side independently around the actual limb pivot. Do not move the wrist or soles along Y.
		pose.translate(sign * (extraOutside - outside * extraWidth) / 16, 0, 0);
		pose.scale(1 + extraWidth, 1, Math.max(1, (2 * voxelScale + CLEARANCE) / depth));
	}

	private static final class SkinLayers {
		static final SkinLayers ACCESS = load();
		private final Class<?> injector;
		private final MethodHandle mesh, visible, config, worldScale, handScale;
		private final Object emptyMesh;

		private SkinLayers() throws ReflectiveOperationException {
			injector = Class.forName("dev.tr7zw.skinlayers.accessor.ModelPartInjector");
			Class<?> meshClass = Class.forName("dev.tr7zw.skinlayers.api.Mesh");
			Class<?> modBase = Class.forName("dev.tr7zw.skinlayers.versionless.ModBase");
			Class<?> configClass = modBase.getField("config").getType();
			var lookup = MethodHandles.publicLookup();
			mesh = lookup.findVirtual(injector, "getInjectedMesh", MethodType.methodType(meshClass))
					.asType(MethodType.methodType(Object.class, Object.class));
			visible = lookup.findVirtual(meshClass, "isVisible", MethodType.methodType(boolean.class))
					.asType(MethodType.methodType(boolean.class, Object.class));
			emptyMesh = meshClass.getField("EMPTY").get(null);
			config = lookup.findStaticGetter(modBase, "config", configClass).asType(MethodType.methodType(Object.class));
			worldScale = scaleGetter(lookup, configClass, "baseVoxelSize");
			handScale = scaleGetter(lookup, configClass, "firstPersonPixelScaling");
		}

		private static MethodHandle scaleGetter(MethodHandles.Lookup lookup, Class<?> config, String field) throws ReflectiveOperationException {
			return lookup.findGetter(config, field, float.class).asType(MethodType.methodType(float.class, Object.class));
		}

		private static SkinLayers load() {
			if (!FabricLoader.getInstance().isModLoaded("skinlayers3d")) return null;
			try {
				return new SkinLayers();
			} catch (ReflectiveOperationException | LinkageError e) {
				MinehouseMenu.LOG.warn("Could not enable optional 3D Skin Layers fit for elemental wardrobe items", e);
				return null;
			}
		}

		float scale(ModelPart shell, boolean firstPerson) {
			if (!injector.isInstance(shell)) return 0;
			try {
				// Query the real sleeve/pants after the host renderer's setup, not just the mod's presence.
				// This respects each skin toggle, the mod config, missing meshes and third-person LOD.
				Object injected = mesh.invokeExact((Object) shell);
				if (injected == null || injected == emptyMesh || !(boolean) visible.invokeExact(injected)) return 0;
				Object settings = config.invokeExact();
				if (settings == null) return 0;
				float scale = (float) (firstPerson ? handScale : worldScale).invokeExact(settings);
				return Float.isFinite(scale) && scale > 0 ? scale : 0;
			} catch (RuntimeException | Error e) {
				throw e;
			} catch (Throwable e) {
				throw new IllegalStateException("Unexpected 3D Skin Layers accessor failure", e);
			}
		}
	}
}
