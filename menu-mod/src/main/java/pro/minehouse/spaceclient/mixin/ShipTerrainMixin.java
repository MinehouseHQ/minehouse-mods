package pro.minehouse.spaceclient.mixin;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import pro.minehouse.spaceclient.ShipBody;

/** A block changed on the client: the ship it flies by Box3D reads its section again ({@link ShipBody#changed}). */
@Mixin(LevelChunk.class)
abstract class ShipTerrainMixin {
	@Shadow
	@Final
	private Level level;

	@Inject(method = "setBlockState", at = @At("RETURN"))
	private void minehouseSpace$shipTerrain(BlockPos pos, BlockState state, int flags, CallbackInfoReturnable<BlockState> cir) {
		if (cir.getReturnValue() != null && level.isClientSide()) {
			ShipBody.changed(level.dimension().identifier().toString(), pos.getX(), pos.getY(), pos.getZ());
		}
	}
}
