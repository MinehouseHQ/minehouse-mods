package pro.minehouse.spaceclient.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import pro.minehouse.spaceclient.ShipClient;

/** At a ship's helm the mouse turns the ship (all the way round; with R held it rolls it), not the player's view. */
@Mixin(Entity.class)
abstract class ShipMouseMixin {
	@Inject(method = "turn", at = @At("HEAD"), cancellable = true)
	private void minehouseSpace$steer(double xo, double yo, CallbackInfo ci) {
		if ((Object) this == Minecraft.getInstance().player && ShipClient.steersWithMouse()) {
			ShipClient.mouseTurn(xo, yo);
			ci.cancel();
		}
	}
}
