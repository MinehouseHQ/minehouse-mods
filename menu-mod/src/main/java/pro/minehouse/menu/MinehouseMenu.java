package pro.minehouse.menu;

import net.fabricmc.api.ClientModInitializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class MinehouseMenu implements ClientModInitializer {
	public static final String MOD_ID = "minehouse-menu";
	public static final Logger LOG = LoggerFactory.getLogger("MineHouse Menu");

	@Override
	public void onInitializeClient() {
		MenuConfig.load();
		PackUpdater.start();
		ServerPack.init();
		pro.minehouse.menu.wardrobe.Wardrobe.init();
		pro.minehouse.menu.tab.TabNet.init();
		pro.minehouse.menu.feed.FeedShots.init();
		pro.minehouse.menu.support.ReportKey.init();
		pro.minehouse.menu.voice.VoiceCaptions.init();
		pro.minehouse.menu.voicechat.VoiceClient.init();
		pro.minehouse.menu.onboarding.Onboarding.init();
		pro.minehouse.menu.video.VideoNet.init();
	}
}
