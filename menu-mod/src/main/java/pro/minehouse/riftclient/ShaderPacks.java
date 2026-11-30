package pro.minehouse.riftclient;

import net.fabricmc.loader.api.FabricLoader;

/**
 * Whether an Iris shader pack is drawing the world (Complementary, BSL and the like). Such a pack
 * replaces the game's shaders: core shaders from resource packs are not used, and every render type
 * is drawn by one of the pack's programs (gbuffers_*), lit and fogged its own way. Asked of Iris's
 * public API by reflection, so this mod needs no Iris to build or run; checked again every 2 s,
 * since the pack can be switched on and off in game.
 */
public final class ShaderPacks {
	private static Boolean inUse;
	private static long checkedAt;

	private ShaderPacks() {
	}

	public static boolean inUse() {
		long now = System.nanoTime();
		if (inUse != null && now - checkedAt < 2_000_000_000L) {
			return inUse;
		}
		checkedAt = now;
		boolean on = false;
		if (FabricLoader.getInstance().isModLoaded("iris")) {
			try {
				Class<?> api = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
				Object instance = api.getMethod("getInstance").invoke(null);
				on = (Boolean) api.getMethod("isShaderPackInUse").invoke(instance);
			} catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
				on = true; // an Iris we don't know: assume a pack is on
			}
		}
		inUse = on;
		return on;
	}
}
