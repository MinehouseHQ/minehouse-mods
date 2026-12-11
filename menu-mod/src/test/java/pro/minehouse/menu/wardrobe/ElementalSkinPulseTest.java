package pro.minehouse.menu.wardrobe;

import java.util.Arrays;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ElementalSkinPulseTest {
    @Test void slowClockInterpolatesSubticksAndWrapsWithoutJump() {
        assertEquals(72, ElementalSkinPulse.PERIOD_TICKS);
        assertNotEquals(ElementalSkinPulse.phase(27, 0), ElementalSkinPulse.phase(27, .5f));
        assertEquals(ElementalSkinPulse.phase(0, 0), ElementalSkinPulse.phase(72, 0));
        assertEquals(ElementalSkinPulse.phase(0, 0), ElementalSkinPulse.phase(Long.MAX_VALUE - Math.floorMod(Long.MAX_VALUE, 72), 0));
    }

    @Test void brightnessRangesFromDeepShadowToMutedHighlight() {
        for (boolean magma : new boolean[]{false, true}) {
            int dark = ElementalSkinPulse.color(0xff676767, (byte) 1, magma, 0);
            int bright = ElementalSkinPulse.color(0xff676767, (byte) 1, magma, ElementalSkinPulse.SAMPLES / 2);
            assertTrue((dark >>> 8 & 255) <= (magma ? 73 : 112));
            assertTrue((bright >>> 8 & 255) - (dark >>> 8 & 255) >= 65);
            assertTrue((bright >>> 8 & 255) <= (magma ? 153 : 205));
        }
    }

    @Test void windRibbonsWrapEveryLimbAndLeaveTheFaceClean() {
        for (boolean slim : new boolean[]{false, true}) {
            byte[] mask = ElementalSkinPulse.mask(false, slim);
            // Body: a ribbon crosses the edge between the right side (x 16..19) and the front (x 20..27).
            boolean crosses = false;
            for (int y = 20; y < 32; y++) crosses |= mask[19 + 64 * y] != 0 && mask[20 + 64 * y] != 0;
            assertTrue(crosses, "ribbons continue across face edges");
            for (int y = 8; y < 16; y++) for (int x = 8; x < 16; x++) assertEquals(0, mask[x + 64 * y], "head front stays clean");
        }
    }

    @Test void secondLayerPixelsMapBackToTheirBaseLimb() {
        assertEquals(22 + 64 * 38, ElementalSkinTexture.overlayOf(22, 22));      // body
        assertEquals(34 + 64 * 5, ElementalSkinTexture.overlayOf(2, 5));          // head
        assertEquals(48 + 64 * 52, ElementalSkinTexture.overlayOf(32, 52));       // left arm
        assertEquals(0 + 64 * 52, ElementalSkinTexture.overlayOf(16, 52));        // left leg
        assertEquals(-1, ElementalSkinTexture.overlayOf(22, 39));                 // already the outer layer
    }

    @Test void colorTravelsGentlyAndDrawsOnlyOnTheAuthoredBaseMask() {
        for (boolean slim : new boolean[]{false, true}) for (boolean magma : new boolean[]{false,true}) {
            int[] base = new int[4096];
            Arrays.fill(base, 0xff4b617a);
            base[0] = 0x00010203;
            byte[] mask = ElementalSkinPulse.mask(magma, slim);
            int[] reference = ElementalSkinPulse.paint(base, mask, magma, 0);
            int variance = 0;
            for (int i = 1; i <= ElementalSkinPulse.SAMPLES; ++i) {
                int[] next = ElementalSkinPulse.paint(base, mask, magma, i % ElementalSkinPulse.SAMPLES);
                for (int p=0; p<4096; ++p) {
                    if (mask[p]==0) assertEquals(base[p], next[p]);
                    assertEquals(base[p]>>>24, next[p]>>>24);
                    for(int shift=0;shift<=16;shift+=8) {
                        int delta = Math.abs((next[p]>>>shift&255)-(reference[p]>>>shift&255));
                        assertTrue(delta <= 11, "visible flash at frame " + i);
                        variance += delta;
                    }
                }
                reference=next;
            }
            assertTrue(variance>2000);
            assertEquals(0, mask[8+64*11], "face stays unpainted");
            assertEquals(0, mask[22+64*39], "outer jacket stays unpainted");
        }
    }
}
