package pro.minehouse.menu.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.renderer.entity.layers.EquipmentLayerRenderer;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.resources.model.EquipmentClientInfo.LayerType;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import pro.minehouse.menu.wardrobe.GhostWings;

/**
 * Elytra of a player who hid their armor: drawn translucent at 10% opacity (no glint).
 * Only the wings layer; armor, trims and other equipment keep vanilla's cutout path.
 */
@Mixin(EquipmentLayerRenderer.class)
abstract class GhostWingsMixin {
	private static final String FULL = "renderLayers(Lnet/minecraft/client/resources/model/EquipmentClientInfo$LayerType;Lnet/minecraft/resources/ResourceKey;Lnet/minecraft/client/model/Model;Ljava/lang/Object;Lnet/minecraft/world/item/ItemStack;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;ILnet/minecraft/resources/Identifier;II)V";

	@WrapOperation(method = FULL, at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/rendertype/RenderTypes;armorCutoutNoCull(Lnet/minecraft/resources/Identifier;)Lnet/minecraft/client/renderer/rendertype/RenderType;"))
	private RenderType minehouse$ghostType(Identifier texture, Operation<RenderType> original,
			@Local(argsOnly = true) LayerType type, @Local(argsOnly = true) Object state, @Local(argsOnly = true) ItemStack stack) {
		return GhostWings.applies(type, state, stack) ? RenderTypes.entityTranslucent(texture) : original.call(texture);
	}

	@WrapOperation(method = FULL, at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/rendertype/RenderTypes;armorCutoutNoCullGlint(Lnet/minecraft/resources/Identifier;)Lnet/minecraft/client/renderer/rendertype/RenderType;"))
	private RenderType minehouse$ghostGlintType(Identifier texture, Operation<RenderType> original,
			@Local(argsOnly = true) LayerType type, @Local(argsOnly = true) Object state, @Local(argsOnly = true) ItemStack stack) {
		return GhostWings.applies(type, state, stack) ? RenderTypes.entityTranslucent(texture) : original.call(texture);
	}

	@ModifyArg(method = FULL, at = @At(value = "INVOKE", ordinal = 0,
			target = "Lnet/minecraft/client/renderer/OrderedSubmitNodeCollector;submitModel(Lnet/minecraft/client/model/Model;Ljava/lang/Object;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/rendertype/RenderType;IIILnet/minecraft/client/renderer/texture/UvMapping;I)V"),
			index = 6)
	private int minehouse$ghostColor(int color, @Local(argsOnly = true) LayerType type, @Local(argsOnly = true) Object state,
			@Local(argsOnly = true) ItemStack stack) {
		return GhostWings.applies(type, state, stack) ? GhostWings.tint(color) : color;
	}
}
