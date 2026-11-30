package pro.minehouse.spaceclient.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.client.Camera;
import net.minecraft.world.entity.Entity;
import pro.minehouse.spaceclient.ShipClient;

/** Riding a ship, the player turns along with it before the camera takes their view. */
@Mixin(Camera.class)
public abstract class ShipCameraMixin {
	@Shadow
	private Entity entity;

	@Inject(method = "alignWithEntity(F)V", at = @At("HEAD"))
	private void minehouseSpace$followShip(float partialTicks, CallbackInfo ci) {
		if (entity != null) {
			ShipClient.followTurn(entity, partialTicks);
		}
	}
}
