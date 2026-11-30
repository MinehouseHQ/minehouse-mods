package pro.minehouse.spaceclient.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.extract.LevelExtractor;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import pro.minehouse.spaceclient.Walk;

/**
 * The dark block over the whole screen when your head is in a block: vanilla looks for it round the feet's x
 * and z at the eyes' height in the world. On a planet's side that is beside the feet, in the ground, so the
 * screen went grey (Timur 30.11, jumping on the Moon). Looked for round the eyes along the face instead.
 */
@Mixin(LevelExtractor.class)
abstract class WalkViewBlockMixin {
	@Inject(method = "getViewBlockingState", at = @At("HEAD"), cancellable = true)
	private static void minehouseSpace$alongFace(LocalPlayer player, Frustum frustum, CallbackInfoReturnable<BlockState> cir) {
		if (player.noPhysics || !Walk.turned(player)) {
			return;
		}
		int f = Walk.face(player);
		Vec3 eye = player.getEyePosition();
		AABB near = frustum.getNearPlaneBounds().move(eye);
		BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
		float w = player.getBbWidth() * 0.8F;
		for (int i = 0; i < 8; i++) {
			Vec3 off = Walk.toWorld(f, new Vec3(((i >> 0) % 2 - 0.5F) * w, ((i >> 1) % 2 - 0.5F) * 0.1F * player.getScale(), ((i >> 2) % 2 - 0.5F) * w));
			at.set(eye.x + off.x, eye.y + off.y, eye.z + off.z);
			BlockState state = player.level().getBlockState(at);
			if (state.getRenderShape() != RenderShape.INVISIBLE && state.isViewBlocking(player.level(), at, near)) {
				cir.setReturnValue(state);
				return;
			}
		}
		cir.setReturnValue(null);
	}
}
