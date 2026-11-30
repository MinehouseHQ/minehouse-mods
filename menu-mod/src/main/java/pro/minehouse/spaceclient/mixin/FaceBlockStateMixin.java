package pro.minehouse.spaceclient.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.ScheduledTickAccess;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import pro.minehouse.spaceclient.FaceBlocks;

/**
 * A block on a planet's side, in that face's frame ({@link FaceBlocks}): its shapes turned into the world,
 * and what holds it up and what its neighbours do to it worked out as if the face were the top.
 */
@Mixin(BlockBehaviour.BlockStateBase.class)
abstract class FaceBlockStateMixin {
	@Inject(method = "getShape(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/phys/shapes/CollisionContext;)Lnet/minecraft/world/phys/shapes/VoxelShape;",
			at = @At("RETURN"), cancellable = true)
	private void minehouseSpace$shape(BlockGetter level, BlockPos pos, CollisionContext context, CallbackInfoReturnable<VoxelShape> cir) {
		turnShape(level, pos, cir);
	}

	@Inject(method = "getCollisionShape(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/phys/shapes/CollisionContext;)Lnet/minecraft/world/phys/shapes/VoxelShape;",
			at = @At("RETURN"), cancellable = true)
	private void minehouseSpace$collision(BlockGetter level, BlockPos pos, CollisionContext context, CallbackInfoReturnable<VoxelShape> cir) {
		turnShape(level, pos, cir);
	}

	/** This one returns a shape kept by the state (not turned): on a side, the one above instead. */
	@Inject(method = "getCollisionShape(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/phys/shapes/VoxelShape;",
			at = @At("HEAD"), cancellable = true)
	private void minehouseSpace$collisionKept(BlockGetter level, BlockPos pos, CallbackInfoReturnable<VoxelShape> cir) {
		BlockState self = (BlockState) (Object) this;
		if (FaceBlocks.face(level, pos) > 0) {
			cir.setReturnValue(self.getCollisionShape(level, pos, CollisionContext.empty()));
		}
	}

	@Inject(method = "getVisualShape", at = @At("RETURN"), cancellable = true)
	private void minehouseSpace$visual(BlockGetter level, BlockPos pos, CollisionContext context, CallbackInfoReturnable<VoxelShape> cir) {
		turnShape(level, pos, cir);
	}

	@Inject(method = "getInteractionShape", at = @At("RETURN"), cancellable = true)
	private void minehouseSpace$interaction(BlockGetter level, BlockPos pos, CallbackInfoReturnable<VoxelShape> cir) {
		turnShape(level, pos, cir);
	}

	private static void turnShape(BlockGetter level, BlockPos pos, CallbackInfoReturnable<VoxelShape> cir) {
		VoxelShape s = cir.getReturnValue();
		if (s.isEmpty() || s == Shapes.block()) {
			return;
		}
		int f = FaceBlocks.face(level, pos);
		if (f > 0) {
			cir.setReturnValue(FaceBlocks.turn(f, s));
		}
	}

	@Inject(method = "canSurvive", at = @At("HEAD"), cancellable = true)
	private void minehouseSpace$survive(LevelReader level, BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
		int f = FaceBlocks.face(level, pos);
		if (f > 0) {
			cir.setReturnValue(((BlockState) (Object) this).canSurvive(FaceBlocks.view(LevelReader.class, level, f, pos), pos));
		}
	}

	@Inject(method = "updateShape", at = @At("HEAD"), cancellable = true)
	private void minehouseSpace$update(LevelReader level, ScheduledTickAccess ticks, BlockPos pos, Direction toNeighbour, BlockPos neighbourPos,
			BlockState neighbourState, RandomSource random, CallbackInfoReturnable<BlockState> cir) {
		int f = FaceBlocks.face(level, pos);
		if (f > 0) {
			cir.setReturnValue(((BlockState) (Object) this).updateShape(FaceBlocks.view(LevelReader.class, level, f, pos), ticks, pos,
					FaceBlocks.turn(f, toNeighbour, false), FaceBlocks.turn(f, pos, neighbourPos, false), neighbourState, random));
		}
	}
}
