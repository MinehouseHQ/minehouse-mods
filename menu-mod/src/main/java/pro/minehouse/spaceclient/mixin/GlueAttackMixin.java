package pro.minehouse.spaceclient.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import pro.minehouse.spaceclient.GlueClient;

/** With the ship glue in hand, a left click on a glued block takes the glue off and does not hit the block. */
@Mixin(MultiPlayerGameMode.class)
abstract class GlueAttackMixin {
	@Inject(method = "startDestroyBlock", at = @At("HEAD"), cancellable = true)
	private void minehouseSpace$unglue(BlockPos pos, Direction direction, CallbackInfoReturnable<Boolean> cir) {
		if (GlueClient.attack(pos, true)) {
			cir.setReturnValue(false);
		}
	}

	@Inject(method = "continueDestroyBlock", at = @At("HEAD"), cancellable = true)
	private void minehouseSpace$keepUngluing(BlockPos pos, Direction direction, CallbackInfoReturnable<Boolean> cir) {
		if (GlueClient.attack(pos, false)) {
			cir.setReturnValue(false);
		}
	}
}
