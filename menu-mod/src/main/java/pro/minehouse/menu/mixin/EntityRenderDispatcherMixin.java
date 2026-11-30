package pro.minehouse.menu.mixin;

import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import pro.minehouse.menu.wardrobe.WardrobeSelf;

/**
 * Hides the server's backpack display; the menu mod draws the backpack on the body instead.
 * In the wardrobe's fitting scene also hides everyone else, so only you are in the picture.
 */
@Mixin(EntityRenderDispatcher.class)
public abstract class EntityRenderDispatcherMixin {
	@Inject(method = "shouldRender", at = @At("HEAD"), cancellable = true)
	private void minehouse$hideBackpack(Entity entity, Frustum frustum, double x, double y, double z, float partialTick, CallbackInfoReturnable<Boolean> cir) {
		if (pro.minehouse.menu.wardrobe.PetCarry.isCarried(entity)) {
			// Drawn in the hands (PetCarry.place): the server's spot may be off screen.
			cir.setReturnValue(!WardrobeSelf.hiddenInFitting(entity));
			return;
		}
		if (WardrobeSelf.isCosmeticDisplay(entity) || WardrobeSelf.hiddenInFitting(entity)) {
			cir.setReturnValue(false);
		}
	}
}
