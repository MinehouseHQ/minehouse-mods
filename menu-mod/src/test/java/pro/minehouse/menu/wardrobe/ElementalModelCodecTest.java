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
