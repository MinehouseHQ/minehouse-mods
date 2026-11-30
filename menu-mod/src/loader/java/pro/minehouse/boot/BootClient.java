package pro.minehouse.boot;

import net.fabricmc.api.ClientModInitializer;

/** Runs the loaded mod's `client` entrypoints, in its order (see {@link Boot}). */
public final class BootClient implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		Boot.runEntrypoints("client", ClientModInitializer.class, ClientModInitializer::onInitializeClient);
	}
}
