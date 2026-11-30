package pro.minehouse.spaceclient.mixin;

import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.phys.Vec3;
import pro.minehouse.spaceclient.FaceBlocks;

/**
 * Placing a block on a planet's side: the side clicked and where on it, in that face's frame
 * ({@link FaceBlocks}), so a slab clicked on the ground lies on it and a torch stands up. The player's yaw
 * and pitch are already the face's (Walk). Only for placing: other uses of a click stay the world's.
 */
@Mixin(UseOnContext.class)
abstract class FacePlaceMixin {
	@Inject(method = "getClickedFace", at = @At("RETURN"), cancellable = true)
	private void minehouseSpace$face(CallbackInfoReturnable<Direction> cir) {
		if ((Object) this instanceof BlockPlaceContext place) {
			int f = FaceBlocks.face(place.getLevel(), place.getClickedPos());
			if (f > 0) {
				cir.setReturnValue(FaceBlocks.turn(f, cir.getReturnValue(), false));
			}
		}
	}

	@Inject(method = "getClickLocation", at = @At("RETURN"), cancellable = true)
	private void minehouseSpace$at(CallbackInfoReturnable<Vec3> cir) {
		if ((Object) this instanceof BlockPlaceContext place) {
			BlockPos c = place.getClickedPos();
			int f = FaceBlocks.face(place.getLevel(), c);
			if (f > 0) {
				Vec3 v = cir.getReturnValue();
				Vector3f l = FaceBlocks.rotation(f).conjugate().transform(new Vector3f((float) (v.x - c.getX() - 0.5), (float) (v.y - c.getY() - 0.5),
						(float) (v.z - c.getZ() - 0.5)));
				cir.setReturnValue(new Vec3(c.getX() + 0.5 + l.x, c.getY() + 0.5 + l.y, c.getZ() + 0.5 + l.z));
			}
		}
	}
}
