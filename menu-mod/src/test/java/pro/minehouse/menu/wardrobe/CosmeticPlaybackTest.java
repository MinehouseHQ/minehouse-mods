package pro.minehouse.menu.wardrobe;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Map;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import pro.minehouse.wardrobe.AnimationFrames;
import pro.minehouse.wardrobe.AnimationFrames.Frame;

/** The client plays cosmetic clips itself from the tables the server loads at join. */
class CosmeticPlaybackTest {
	private static final int WEARER = 7;
	private static final String TABLE = """
			{"cat_hat": {"slot": "hat", "frames": 10, "fps": 20,
			  "clips": {"idle": {"start": 0, "frames": 10, "loop": true}, "walk": {"start": 10, "frames": 8, "loop": true}}},
			 "wings": {"slot": "backpack", "frames": 24, "fps": 12, "clips": {"idle": {"start": 0, "frames": 24, "loop": true}}}}
			""";

	@AfterEach
	void clear() {
		WardrobeNet.reset();
	}

	@Test
	void parsesTheClipTables() {
		var table = WardrobeNet.parseAnimations(JsonParser.parseString(TABLE).getAsJsonObject());
		var hat = table.get("cat_hat");
		assertEquals("hat", hat.slot());
		assertEquals(20, hat.fps());
		assertTrue(hat.reacts());
		assertEquals(new WardrobeNet.Clip(10, 8, true), hat.clips().get("walk"));
		assertFalse(table.get("wings").reacts());
		assertEquals(new WardrobeNet.Clip(0, 24, true), table.get("wings").idle());
	}

	@Test
	void playsTablesLocallyAndLeavesServerTimelinesToTheServer() {
		WardrobeNet.animations = WardrobeNet.parseAnimations(JsonParser.parseString(TABLE).getAsJsonObject());
		var hat = WardrobeNet.animation("cat_hat");
		assertTrue(CosmeticMotion.clientPlays(hat));
		assertFalse(CosmeticMotion.clientPlays(WardrobeNet.animation("luma")), "not in the table: server frames");
		assertFalse(CosmeticMotion.clientPlays(null));

		// An unseen wearer idles: the idle loop at 20 fps, between two of its frames.
		var idle = CosmeticMotion.play(WEARER, hat);
		assertTrue(idle.a() >= 0 && idle.a() < 10);
		assertEquals(hat.idle().next(idle.a()), idle.b());

		// The server only says whether it is shown; the client picks the frame.
		WardrobeNet.animation = new AnimationFrames(WEARER, new Frame("cat_hat", 15), Frame.NONE, Frame.NONE);
		var worn = CosmeticMotion.worn(WEARER, hat, false);
		assertTrue(CosmeticMotion.draw(worn));
		assertTrue(worn.a() < 10, "plays idle itself rather than the server's walk frame");
		WardrobeNet.animation = new AnimationFrames(WEARER, Frame.NONE, Frame.NONE, Frame.NONE);
		assertFalse(CosmeticMotion.draw(CosmeticMotion.worn(WEARER, hat, false)), "hidden by the server stays hidden");
	}

	@Test
	void resetForgetsTheTables() {
		WardrobeNet.animations = Map.of("cat_hat", WardrobeNet.parseAnimations(JsonParser.parseString(TABLE).getAsJsonObject()).get("cat_hat"));
		WardrobeNet.reset();
		assertTrue(WardrobeNet.animations.isEmpty());
		assertNull(WardrobeNet.animation("cat_hat"));
	}
}
