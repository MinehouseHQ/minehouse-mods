package pro.minehouse.menu.wardrobe;

import com.mojang.serialization.JsonOps;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import net.minecraft.SharedConstants;
import net.minecraft.client.multiplayer.ClientRegistryLayer;
import net.minecraft.client.renderer.item.ClientItem;
import net.minecraft.client.renderer.item.ItemModels;
import net.minecraft.client.resources.model.cuboid.CuboidModel;
import net.minecraft.server.Bootstrap;
import net.minecraft.util.PlaceholderLookupProvider;
import net.minecraft.util.StrictJsonParser;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class ElementalModelCodecTest {
    @Test
    void mantisHasExactlyFourF0ArmVariantsWithNativeModels() throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        ItemModels.bootstrap();
        var ops = new PlaceholderLookupProvider(ClientRegistryLayer.createRegistryAccess().compositeAccess())
                .createSerializationContext(JsonOps.INSTANCE);
        for (String arm : List.of("right_arm", "left_arm", "right_arm_wide", "left_arm_wide")) {
            String key = "elemental/mantis/" + arm + "/f0";
            try (var item = resource("items/" + key + ".json"); var mesh = resource("models/" + key + ".json")) {
                var json = StrictJsonParser.parse(item);
                assertEquals("minehouse-menu:" + key, json.getAsJsonObject().getAsJsonObject("model").get("model").getAsString());
                assertNotNull(ClientItem.CODEC.parse(ops, json).getOrThrow(), key);
                assertNotNull(CuboidModel.fromStream(mesh), key);
            }
        }
        for (String path : List.of("right_arm/f1", "left_arm_wide/f95", "right_leg/f0", "left_leg/f0", "step/f0")) {
            for (String type : List.of("items", "models")) {
                assertNull(getClass().getResource("/assets/minehouse-menu/" + type + "/elemental/mantis/" + path + ".json"));
            }
        }
    }

    @Test
    void allLimbAndStepAssetsLoadWithTheNativeCodecs() throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        ItemModels.bootstrap();
        var ops = new PlaceholderLookupProvider(ClientRegistryLayer.createRegistryAccess().compositeAccess())
                .createSerializationContext(JsonOps.INSTANCE);
        for (String theme : List.of("ember", "rime", "end")) {
            for (String part : List.of("right_arm", "left_arm", "right_arm_wide", "left_arm_wide", "right_leg", "left_leg", "step")) {
                int count = part.equals("step") ? 109 : 288;
                if (theme.equals("end")) count = part.equals("step") ? 37 : 96;
                for (int frame = 0; frame < count; frame++) {
                    String path = "elemental/" + theme + "/" + part + "/f" + frame + ".json";
                    try (var item = resource("items/" + path); var mesh = resource("models/" + path)) {
                        assertNotNull(ClientItem.CODEC.parse(ops, StrictJsonParser.parse(item)).getOrThrow(), path);
                        assertNotNull(CuboidModel.fromStream(mesh), path);
                    } catch (Exception e) {
                        throw new AssertionError(path, e);
                    }
                }
            }
        }
    }

    @Test
    void nativeMagmaAndWindFramesResolveWithoutDemoSkins() throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        ItemModels.bootstrap();
        var ops = new PlaceholderLookupProvider(ClientRegistryLayer.createRegistryAccess().compositeAccess())
                .createSerializationContext(JsonOps.INSTANCE);
        for (String kind : List.of("magma", "wind")) {
            var parts = new java.util.ArrayList<>(List.of("right_arm", "left_arm", "right_arm_wide", "left_arm_wide",
                    "right_leg", "left_leg", "step"));
            if (kind.equals("wind")) parts.addAll(List.of("body", "body_wide"));
            for (String part : parts) {
                for (int frame = 0; frame < (part.equals("step") ? 36 : kind.equals("wind") ? 120 : 96); frame++) {
                    String key = "elemental/" + kind + "/" + part + "/f" + frame;
                    try (var item = resource("items/" + key + ".json"); var mesh = resource("models/" + key + ".json")) {
                        var selector = StrictJsonParser.parse(item);
                        assertNotNull(ClientItem.CODEC.parse(ops, selector).getOrThrow(), key);
                        assertEquals("minehouse-menu:" + key, selector.getAsJsonObject().getAsJsonObject("model").get("model").getAsString());
                        var raw = StrictJsonParser.parse(mesh).getAsJsonObject();
                        assertNotNull(CuboidModel.fromStream(new java.io.StringReader(raw.toString())), key);
                        for (var entry : raw.getAsJsonObject("textures").entrySet()) {
                            String texture = entry.getValue().getAsString();
                            if (texture.startsWith("#")) continue;
                            var id = net.minecraft.resources.Identifier.parse(texture);
                            assertEquals("minehouse-menu", id.getNamespace());
                            try (var png = getClass().getResourceAsStream("/assets/minehouse-menu/textures/" + id.getPath() + ".png")) {
                                assertNotNull(png, texture);
                                assertNotNull(javax.imageio.ImageIO.read(png), texture);
                            }
                        }
                        if (part.endsWith("leg")) {
                            boolean right = part.equals("right_leg");
                            assertEquals(true, raw.getAsJsonArray("elements").asList().stream().anyMatch(element -> {
                                var box = element.getAsJsonObject();
                                float x = box.getAsJsonArray(right ? "to" : "from").get(0).getAsFloat();
                                return box.getAsJsonObject("faces").has(right ? "east" : "west")
                                        && (right ? x > 10.25f : x < 5.75f);
                            }), key + " must cover the inner leg outside vanilla pants");
                        }
                    }
                }
            }
        }
        assertNull(getClass().getResource("/assets/elementshot/textures/entity/skin_0_0_0.png"));
    }

    @Test
    void firstPersonEmberInheritsEveryArmPoseButUsesItsOwnAtlas() throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        ItemModels.bootstrap();
        var ops = new PlaceholderLookupProvider(ClientRegistryLayer.createRegistryAccess().compositeAccess())
                .createSerializationContext(JsonOps.INSTANCE);
        for (String arm : List.of("right_arm", "left_arm", "right_arm_wide", "left_arm_wide")) {
            for (int frame = 0; frame < 288; frame++) {
                String key = "elemental/ember/first_person/" + arm + "/f" + frame;
                try (var item = resource("items/" + key + ".json"); var mesh = resource("models/" + key + ".json")) {
                    var selector = StrictJsonParser.parse(item);
                    assertNotNull(ClientItem.CODEC.parse(ops, selector).getOrThrow(), key);
                    assertEquals("minehouse-menu:" + key, selector.getAsJsonObject().getAsJsonObject("model").get("model").getAsString());
                    var model = StrictJsonParser.parse(mesh).getAsJsonObject();
                    assertEquals("minehouse-menu:elemental/ember/" + arm + "/f" + frame, model.get("parent").getAsString());
                    assertEquals("minehouse-menu:item/elemental/ember_first_person", model.getAsJsonObject("textures").get("0").getAsString());
                }
            }
        }
        assertNotNull(getClass().getResource("/assets/minehouse-menu/textures/item/elemental/ember_first_person.png"));
    }

    private static InputStreamReader resource(String path) {
        var stream = ElementalModelCodecTest.class.getResourceAsStream("/assets/minehouse-menu/" + path);
        assertNotNull(stream, path);
        return new InputStreamReader(stream, StandardCharsets.UTF_8);
    }
}
