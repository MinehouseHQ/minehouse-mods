package pro.minehouse.spaceclient.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import pro.minehouse.spaceclient.Walk;

/** A player on a planet's side: box along the face, eyes over the feet along its up, looking in its frame, no falling hurt. */
@Mixin(Entity.class)
abstract class WalkEntityMixin implements Walk.Faced {
	@org.spongepowered.asm.mixin.Unique
	private int minehouseSpace$face;

	@Override
	public int minehouseSpace$face() {
		return minehouseSpace$face;
	}

	@Override
	public void minehouseSpace$setFace(int facePlusOne) {
		minehouseSpace$face = facePlusOne;
	}

	@Shadow
	private EntityDimensions dimensions;
	@Shadow
	public double xo;
	@Shadow
	public double yo;
	@Shadow
	public double zo;

	@Shadow
	public abstract float getEyeHeight();

	@Shadow
	public abstract Vec3 position();

	@Inject(method = "makeBoundingBox(Lnet/minecraft/world/phys/Vec3;)Lnet/minecraft/world/phys/AABB;", at = @At("HEAD"), cancellable = true)
	private void minehouseSpace$box(Vec3 pos, CallbackInfoReturnable<AABB> cir) {
		int f = Walk.face((Entity) (Object) this);
		if (f > 0 && f < Walk.FLOAT) {
			cir.setReturnValue(Walk.box(f, dimensions, pos));
		}
	}

	@Inject(method = "getEyePosition()Lnet/minecraft/world/phys/Vec3;", at = @At("HEAD"), cancellable = true)
	private void minehouseSpace$eye(CallbackInfoReturnable<Vec3> cir) {
		int f = Walk.face((Entity) (Object) this);
		if (f > 0) {
			cir.setReturnValue(Walk.eye(f, position(), getEyeHeight()));
		}
	}

	@Inject(method = "getEyePosition(F)Lnet/minecraft/world/phys/Vec3;", at = @At("HEAD"), cancellable = true)
	private void minehouseSpace$eyeAt(float partial, CallbackInfoReturnable<Vec3> cir) {
		int f = Walk.face((Entity) (Object) this);
		if (f > 0) {
			Vec3 at = position();
			Vec3 feet = new Vec3(Mth.lerp(partial, xo, at.x), Mth.lerp(partial, yo, at.y), Mth.lerp(partial, zo, at.z));
			cir.setReturnValue(Walk.eye(f, feet, getEyeHeight()));
		}
	}

	@Inject(method = "getViewVector(F)Lnet/minecraft/world/phys/Vec3;", at = @At("RETURN"), cancellable = true)
	private void minehouseSpace$view(float partial, CallbackInfoReturnable<Vec3> cir) {
		int f = Walk.face((Entity) (Object) this);
		if (f > 0) {
			cir.setReturnValue(Walk.toWorld(f, cir.getReturnValue()));
		}
	}

	@Inject(method = "getLookAngle()Lnet/minecraft/world/phys/Vec3;", at = @At("RETURN"), cancellable = true)
	private void minehouseSpace$look(CallbackInfoReturnable<Vec3> cir) {
		int f = Walk.face((Entity) (Object) this);
		if (f > 0) {
			cir.setReturnValue(Walk.toWorld(f, cir.getReturnValue()));
		}
	}

	@Inject(method = "checkFallDamage(DZLnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;)V", at = @At("HEAD"), cancellable = true)
	private void minehouseSpace$noFall(double ya, boolean onGround, BlockState state, BlockPos pos, CallbackInfo ci) {
		if (Walk.turned((Entity) (Object) this)) {
			((Entity) (Object) this).resetFallDistance();
			ci.cancel();
		}
	}
}
