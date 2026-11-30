package pro.minehouse.spaceclient.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import pro.minehouse.spaceclient.Walk;

/** A player works out their face every tick; on a side, sneaking does not hold them at a vanilla edge and poses fit along the face. */
@Mixin(Player.class)
abstract class WalkPlayerMixin {
	@Inject(method = "tick", at = @At("HEAD"))
	private void minehouseSpace$face(CallbackInfo ci) {
		Walk.update((Player) (Object) this);
	}

	@Inject(method = "maybeBackOffFromEdge", at = @At("HEAD"), cancellable = true)
	private void minehouseSpace$noEdge(Vec3 delta, MoverType type, CallbackInfoReturnable<Vec3> cir) {
		if (Walk.turned((Player) (Object) this)) {
			cir.setReturnValue(delta);
		}
	}

	@Inject(method = "canPlayerFitWithinBlocksAndEntitiesWhen", at = @At("HEAD"), cancellable = true)
	private void minehouseSpace$fits(Pose pose, CallbackInfoReturnable<Boolean> cir) {
		Player self = (Player) (Object) this;
		int f = Walk.face(self);
		if (f > 0 && f < Walk.FLOAT) {
			cir.setReturnValue(self.level().noCollision(self, Walk.box(f, self.getDimensions(pose), self.position()).deflate(1.0E-7)));
		}
	}
}
