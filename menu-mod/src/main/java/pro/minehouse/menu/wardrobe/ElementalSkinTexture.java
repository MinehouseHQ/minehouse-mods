package pro.minehouse.menu.wardrobe;

import com.mojang.blaze3d.platform.NativeImage;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.SimpleTexture;
import net.minecraft.core.ClientAsset;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.PlayerModelType;
import net.minecraft.world.entity.player.PlayerSkin;

/** A small render-thread cache of composed textures. It never writes into a downloaded skin. */
public final class ElementalSkinTexture {
    public static final net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey<String> KIND =
            net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey.create(() -> "minehouse:elemental_skin");
    private static final int LIMIT = 32;
    private static final int KEEP_TICKS = 100;
    private static final Map<Key, Entry> CACHE = new HashMap<>();
    private static long tick;
    private static long nextId;

    private record Key(Identifier source, boolean magma, boolean slim) {}

    private static final class Entry {
        final Object revision;
        final ClientAsset.ResourceTexture asset;
        final DynamicTexture texture;
        final int[] base;
        int phase = -1;
        long lastUse = tick;

        Entry(Object revision, NativeImage source) {
            this.revision = revision;
            Identifier path = Identifier.fromNamespaceAndPath("minehouse-menu", "generated/elemental_skin/" + nextId++);
            asset = new ClientAsset.ResourceTexture(path, path);
            base = source.getPixels();
            texture = new DynamicTexture(path::toString, 64, 64, false);
            texture.getPixels().copyFrom(source);
        }
    }

    private ElementalSkinTexture() {}

    static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            tick++;
            CACHE.values().removeIf(entry -> {
                if (tick - entry.lastUse < KEEP_TICKS) return false;
                mc.getTextureManager().release(entry.asset.texturePath());
                return true;
            });
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, mc) -> {
            CACHE.values().forEach(entry -> mc.getTextureManager().release(entry.asset.texturePath()));
            CACHE.clear();
        });
    }

    public static void apply(Minecraft mc, AvatarRenderState state, String kind, long worldTick, float partial) {
        PlayerSkin skin = state.skin;
        if ((!"magma".equals(kind) && !"wind".equals(kind)) || skin == null || skin.body() == null
                || state.isInvisible || state.isSpectator) return;
        var key = new Key(skin.body().texturePath(), "magma".equals(kind), skin.model() == PlayerModelType.SLIM);
        var manager = mc.getTextureManager();
        var source = manager.getTexture(key.source());
        Object revision;
        if (source instanceof DynamicTexture dynamic) revision = dynamic.getPixels();
        else if (source instanceof SimpleTexture) revision = source.getTexture();
        else return;
        if (revision == null) return;

        var entry = CACHE.get(key);
        if (entry == null || entry.revision != revision) {
            // A full cache falls back to the original skin, not a stale texture or another player's skin.
            if (entry == null && CACHE.size() >= LIMIT) return;
            Entry replacement;
            if (source instanceof DynamicTexture dynamic) {
                replacement = create(revision, dynamic.getPixels());
            } else if (source instanceof SimpleTexture simple) {
                try (var stream = mc.getResourceManager().open(simple.resourceId()); var image = NativeImage.read(stream)) {
                    replacement = create(revision, image);
                } catch (IOException ignored) {
                    return;
                }
            } else return;
            if (replacement == null) return;
            if (entry != null) manager.release(entry.asset.texturePath());
            entry = replacement;
            manager.register(entry.asset.texturePath(), entry.texture);
            CACHE.put(key, entry);
        }
        entry.lastUse = tick;
        int phase = ElementalSkinPulse.phase(worldTick, partial);
        if (entry.phase != phase) {
            var mask = ElementalSkinPulse.mask(key.magma(), key.slim());
            NativeImage image = entry.texture.getPixels();
            for (int i = 0; i < mask.length; i++) if (mask[i] != 0) {
                image.setPixel(i % 64, i / 64, ElementalSkinPulse.color(entry.base[i], mask[i], key.magma(), phase));
                // An opaque second layer hides the stroke underneath: carry the same light across it.
                int over = overlayOf(i % 64, i / 64);
                if (over >= 0 && entry.base[over] >>> 24 == 255) {
                    image.setPixel(over % 64, over / 64, ElementalSkinPulse.color(entry.base[over], mask[i], key.magma(), phase));
                }
            }
            entry.texture.upload();
            entry.phase = phase;
        }
        state.skin = new PlayerSkin(entry.asset, skin.cape(), skin.elytra(), skin.model(), skin.secure());
    }

    /** Index of the second-layer pixel over base-layer pixel (x, y), or -1. Limb layouts of a 64x64 skin. */
    static int overlayOf(int x, int y) {
        int dx, dy;
        if (y < 16 && x < 32) { dx = 32; dy = 0; }                       // head
        else if (y >= 16 && y < 32 && x >= 16 && x < 40) { dx = 0; dy = 16; } // body
        else if (y >= 16 && y < 32 && x < 16) { dx = 0; dy = 16; }            // right leg
        else if (y >= 16 && y < 32 && x >= 40) { dx = 0; dy = 16; }           // right arm
        else if (y >= 48 && x >= 16 && x < 32) { dx = -16; dy = 0; }          // left leg
        else if (y >= 48 && x >= 32 && x < 48) { dx = 16; dy = 0; }           // left arm
        else return -1;
        int nx = x + dx, ny = y + dy;
        return nx < 0 || nx >= 64 || ny < 0 || ny >= 64 ? -1 : ny * 64 + nx;
    }

    private static Entry create(Object revision, NativeImage image) {
        return image != null && !image.isClosed() && image.getWidth() == 64 && image.getHeight() == 64
                && image.format() == NativeImage.Format.RGBA ? new Entry(revision, image) : null;
    }
}
