package pro.minehouse.boot;

import net.fabricmc.api.ModInitializer;

/** Runs the loaded mod's `main` entrypoints, if it ever has any (see {@link Boot}). */
public final class BootMain implements ModInitializer {
	@Override
	public void onInitialize() {
		Boot.runEntrypoints("main", ModInitializer.class, ModInitializer::onInitialize);
	}
}
