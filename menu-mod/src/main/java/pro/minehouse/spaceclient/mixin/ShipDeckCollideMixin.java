package pro.minehouse.spaceclient.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import pro.minehouse.spaceclient.ShipDeck;

/** The local player bumps into ships' blocks and stands on them (ShipDeck). */
@Mixin(Entity.class)
abstract class ShipDeckCollideMixin {
	@Inject(method = "collide(Lnet/minecraft/world/phys/Vec3;)Lnet/minecraft/world/phys/Vec3;", at = @At("RETURN"), cancellable = true)
	private void minehouseSpace$ships(Vec3 movement, CallbackInfoReturnable<Vec3> cir) {
		Entity self = (Entity) (Object) this;
		if (!self.level().isClientSide() || self != Minecraft.getInstance().player || self.isPassenger() || self.isSpectator()) {
			return;
		}
		Vec3 result = ShipDeck.collide(self, cir.getReturnValue());
		if (result != cir.getReturnValue()) {
			cir.setReturnValue(result);
		}
	}
}
