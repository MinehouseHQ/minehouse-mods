package pro.minehouse.spaceclient.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import pro.minehouse.spaceclient.ShipClient;

/**
 * On the ship this client flies, riders (the pilot on their seat, the ship's own displays) go where
 * the ship is here, not where the server's seat and root display got to a moment ago.
 */
@Mixin(Entity.class)
abstract class ShipRiderMixin {
	@Inject(method = "positionRider(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/entity/Entity$MoveFunction;)V", at = @At("RETURN"))
	private void minehouseSpace$followPrediction(Entity passenger, Entity.MoveFunction moveFunction, CallbackInfo ci) {
		if (!passenger.level().isClientSide()) {
			return;
		}
		Vec3 shift = ShipClient.riderShift((Entity) (Object) this, passenger);
		if (shift != null) {
			passenger.setPos(passenger.getX() + shift.x, passenger.getY() + shift.y, passenger.getZ() + shift.z);
		}
	}
}
