package pro.minehouse.spaceclient.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import pro.minehouse.spaceclient.ShipClient;

/** Holding R at a ship's helm, moving the mouse sideways rolls the ship and the view stays put. */
@Mixin(Entity.class)
abstract class ShipMouseMixin {
	@Inject(method = "turn", at = @At("HEAD"), cancellable = true)
	private void minehouseSpace$roll(double xo, double yo, CallbackInfo ci) {
		if ((Object) this == Minecraft.getInstance().player && ShipClient.rollsWithMouse()) {
			ShipClient.mouseRoll(xo);
			ci.cancel();
		}
	}
}
