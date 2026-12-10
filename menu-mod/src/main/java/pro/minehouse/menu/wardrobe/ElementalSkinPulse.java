package pro.minehouse.menu.wardrobe;

import java.io.IOException;

/** Skin-local traveling light; mask encodes vertical phase, never pixels of another player's skin. */
final class ElementalSkinPulse {
    static final int PERIOD_TICKS = 72;
    static final int SAMPLES = 216;
    static final int SIZE = 64;
    private static final double[] WAVE = new double[SAMPLES];
    private static final byte[][] MASKS = { load("wind-wide"), load("wind-slim"), load("magma-wide"), load("magma-slim") };
    static {
        for (int i = 0; i < SAMPLES; i++) WAVE[i] = .5 - .5 * Math.cos(Math.TAU * i / SAMPLES);
    }

    private ElementalSkinPulse() {}

    static int phase(long ticks, float partialTick) {
        double sample = Math.floorMod(ticks, PERIOD_TICKS) + Math.clamp(partialTick, 0f, 1f);
        return (int) (sample * (SAMPLES / PERIOD_TICKS)) % SAMPLES;
    }

    static byte[] mask(boolean magma, boolean slim) {
        return MASKS[(magma ? 2 : 0) + (slim ? 1 : 0)];
    }

    private static byte[] load(String name) {
        String path = "/assets/minehouse-menu/elemental-skin/" + name + ".mask";
        try (var stream = ElementalSkinPulse.class.getResourceAsStream(path)) {
            if (stream == null) throw new IOException("Missing " + path);
            byte[] data = stream.readAllBytes();
            if (data.length != SIZE * SIZE) throw new IOException("Unexpected size: " + path);
            return data;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    static int[] paint(int[] base, byte[] mask, boolean magma, int phase) {
        int[] result = base.clone();
        for (int i = 0; i < base.length; i++) {
            if (mask[i] != 0) result[i] = color(base[i], mask[i], magma, phase);
        }
        return result;
    }

    static int color(int base, byte mask, boolean magma, int phase) {
        if (mask == 0 || base >>> 24 != 255) return base;
        int offset = Byte.toUnsignedInt(mask) - 1;
        double light = WAVE[Math.floorMod(phase - offset, SAMPLES)];
        int low = magma ? 0x79301d : 0x566079;
        int high = magma ? 0xef8e4b : 0xc9d3e7;
        int red = base >>> 16 & 255, green = base >>> 8 & 255, blue = base & 255;
        double weight = magma ? .83 : ((red + green + blue) > 528 ? .51 : .76);
        return (base & 0xff000000) | channel(red, low >>> 16, high >>> 16, light, weight) << 16
                | channel(green, low >>> 8 & 255, high >>> 8 & 255, light, weight) << 8
                | channel(blue, low & 255, high & 255, light, weight);
    }

    private static int channel(int base, int low, int high, double light, double weight) {
        return (int) Math.round(base + (low + (high - low) * light - base) * weight);
    }
}
