package pro.minehouse.spaceclient.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import pro.minehouse.spaceclient.Walk;

/** Walking, jumping and floating on a planet's side, in its frame ({@link Walk#travel}), for players and mobs. */
@Mixin(LivingEntity.class)
abstract class WalkLivingMixin implements Walk.LivingEntityJumping {
	@Shadow
	protected boolean jumping;

	@Shadow
	protected abstract float getJumpPower();

	@Override
	public boolean minehouseSpace$jumping() {
		return jumping;
	}

	/** Mobs work out their face every tick as players do (players in their own tick, {@code WalkPlayerMixin}). */
	@Inject(method = "tick", at = @At("HEAD"))
	private void minehouseSpace$face(CallbackInfo ci) {
		LivingEntity self = (LivingEntity) (Object) this;
		if (!(self instanceof net.minecraft.world.entity.player.Player)) {
			Walk.update(self);
		}
	}

	/** A mob on a side faces the way it looks: vanilla turns its body by how it moved in the world's x and z. */
	@Inject(method = "tick", at = @At("RETURN"))
	private void minehouseSpace$body(CallbackInfo ci) {
		LivingEntity self = (LivingEntity) (Object) this;
		if (!(self instanceof net.minecraft.world.entity.player.Player) && Walk.turned(self)) {
			self.setYBodyRot(self.getYHeadRot());
		}
	}

	@Inject(method = "travel", at = @At("HEAD"), cancellable = true)
	private void minehouseSpace$travel(Vec3 input, CallbackInfo ci) {
		LivingEntity self = (LivingEntity) (Object) this;
		int f = Walk.face(self);
		if (f > 0 && self.isLocalInstanceAuthoritative() && !self.isPassenger() && !self.isInLiquid()) {
			Walk.travel(self, input, f);
			ci.cancel();
		}
	}

	@Inject(method = "jumpFromGround", at = @At("HEAD"), cancellable = true)
	private void minehouseSpace$jump(CallbackInfo ci) {
		LivingEntity self = (LivingEntity) (Object) this;
		int f = Walk.face(self);
		if (f > 0 && f < Walk.FLOAT) {
			Walk.jump(self, f, getJumpPower());
			ci.cancel();
		}
	}

	@Inject(method = "maxUpStep", at = @At("HEAD"), cancellable = true)
	private void minehouseSpace$noVanillaStep(CallbackInfoReturnable<Float> cir) {
		if (Walk.turned((LivingEntity) (Object) this)) {
			cir.setReturnValue(0f);
		}
	}
}
