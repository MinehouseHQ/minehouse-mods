package pro.minehouse.spaceclient.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.world.entity.Entity;
import pro.minehouse.spaceclient.ShipClient;

/** A ship's block displays are not drawn: {@link ShipClient} draws the whole ship as one model. */
@Mixin(EntityRenderer.class)
public abstract class ShipDisplayMixin {
	@Inject(method = "shouldRender", at = @At("HEAD"), cancellable = true)
	private void minehouseSpace$hideShipBlocks(Entity entity, Frustum culler, double camX, double camY, double camZ, float partialTicks,
			CallbackInfoReturnable<Boolean> cir) {
		if (ShipClient.hidden(entity)) {
			cir.setReturnValue(false);
		}
	}
}
