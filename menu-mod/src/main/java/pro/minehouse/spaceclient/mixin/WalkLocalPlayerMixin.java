package pro.minehouse.spaceclient.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.client.player.LocalPlayer;
import pro.minehouse.spaceclient.Walk;

/**
 * On a planet's side vanilla's push out of blocks would see the ground under you (to the side, in the
 * world) as a wall you are stuck in and shove you off it every tick.
 */
@Mixin(LocalPlayer.class)
abstract class WalkLocalPlayerMixin {
	@Inject(method = "moveTowardsClosestSpace", at = @At("HEAD"), cancellable = true)
	private void minehouseSpace$noPush(double x, double z, CallbackInfo ci) {
		if (Walk.turned((LocalPlayer) (Object) this)) {
			ci.cancel();
		}
	}
}
