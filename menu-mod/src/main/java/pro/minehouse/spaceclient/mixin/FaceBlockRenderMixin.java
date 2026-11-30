package pro.minehouse.spaceclient.mixin;

import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.block.BlockQuadOutput;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.chunk.SectionCompiler;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.BlockPos;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import pro.minehouse.spaceclient.FaceBlocks;

/**
 * Blocks on a planet's side drawn in that face's frame ({@link FaceBlocks}): the model is built as if the face
 * were the top (its neighbours, light and shading looked up turned), then every quad is turned about the
 * block's middle into the world. Plain cubes with no states (stone, calcite) look the same either way and are
 * left alone.
 */
@Mixin(SectionCompiler.class)
abstract class FaceBlockRenderMixin {
	@WrapOperation(method = "compile", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/block/ModelBlockRenderer;tesselateBlock(Lnet/minecraft/client/renderer/block/BlockQuadOutput;FFFLnet/minecraft/client/renderer/block/BlockAndTintGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/client/renderer/block/dispatch/BlockStateModel;J)V"))
	private void minehouseSpace$turn(ModelBlockRenderer renderer, BlockQuadOutput output, float x, float y, float z, BlockAndTintGetter level,
			BlockPos pos, BlockState state, BlockStateModel model, long seed, Operation<Void> original) {
		ClientLevel world = Minecraft.getInstance().level;
		int f = world == null || state.isSolidRender() && state.getProperties().isEmpty() ? 0 : FaceBlocks.face(world, pos);
		if (f == 0) {
			original.call(renderer, output, x, y, z, level, pos, state, model, seed);
			return;
		}
		BlockPos at = pos.immutable();
		BlockQuadOutput turned = (qx, qy, qz, quad, instance) -> output.put(qx, qy, qz, turn(f, quad), instance);
		original.call(renderer, turned, x, y, z, FaceBlocks.view(BlockAndTintGetter.class, level, f, at), at, state, model, seed);
	}

	private static BakedQuad turn(int f, BakedQuad q) {
		return new BakedQuad(corner(f, q.position0()), corner(f, q.position1()), corner(f, q.position2()), corner(f, q.position3()),
				q.packedUV0(), q.packedUV1(), q.packedUV2(), q.packedUV3(), FaceBlocks.turn(f, q.direction(), true), q.materialInfo());
	}

	private static Vector3f corner(int f, org.joml.Vector3fc p) {
		return FaceBlocks.turnInBlock(f, p.x(), p.y(), p.z());
	}
}
