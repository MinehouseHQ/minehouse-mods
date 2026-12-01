package pro.minehouse.menu;

import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Title screen splashes for a game not in Russian. Our resource pack replaces the vanilla
 * texts/splashes.txt with Russian lines, and the splash file has no languages, so English
 * players get one of these instead (see TitleScreenMixin). Keep the two lists in step.
 */
public final class SplashesEn {
	private SplashesEn() {
	}

	static final List<String> LINES = List.of(
			"Welcome home!",
			"Vanilla, only better!",
			"No pay-to-win perks!",
			"No wipes!",
			"You hear your neighbour only when they're close!",
			"CoreProtect sees everything!",
			"No griefing!",
			"Ask your neighbour first!",
			"Diamonds are the best currency!",
			"Join our Discord!",
			"Building together!",
			"Your confirmation code is waiting!",
			"Your nickname is protected!",
			"Sit on a stair!",
			"Plant a cherry grove!",
			"Build a railway!",
			"Find ancient debris!",
			"Open a shop near spawn!",
			"Give back other people's diamonds!",
			"Tame a cat!",
			"Brew a night vision potion!",
			"Events on weekends!",
			"The whole world map in your browser!",
			"Ping, don't shout!",
			"Keep your base safe!",
			"Fair survival!",
			"It's cosy here!",
			"The creeper wants to be friends too!",
			"Don't dig straight down!",
			"Mending now costs 60!",
			"Item frames can be waxed!",
			"Made with love!",
			"Hello from MineHouse!");

	private static String chosen;

	/** One splash per game session, like vanilla keeps its splash while the title screen is reopened. */
	public static String get() {
		if (chosen == null) {
			chosen = LINES.get(ThreadLocalRandom.current().nextInt(LINES.size()));
		}
		return chosen;
	}
}
