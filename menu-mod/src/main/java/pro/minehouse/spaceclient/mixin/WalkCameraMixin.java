package pro.minehouse.spaceclient.mixin;

import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.client.Camera;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import pro.minehouse.spaceclient.WalkView;

/** On a planet's side the camera looks in that face's frame, from eyes over the feet along its up. */
@Mixin(Camera.class)
abstract class WalkCameraMixin {
	@Shadow
	private Entity entity;
	@Shadow
	@Final
	private static Vector3fc FORWARDS;
	@Shadow
	@Final
	private static Vector3fc UP;
	@Shadow
	@Final
	private static Vector3fc LEFT;
	@Shadow
	@Final
	private Quaternionf rotation;
	@Shadow
	@Final
	private Vector3f forwards;
	@Shadow
	@Final
	private Vector3f up;
	@Shadow
	@Final
	private Vector3f left;
	@Shadow
	private int matrixPropertiesDirty;
	@Shadow
	private boolean detached;
	@Shadow
	private float eyeHeight;
	@Shadow
	private float eyeHeightOld;

	@Shadow
	protected abstract void setPosition(Vec3 position);

	@Inject(method = "alignWithEntity(F)V", at = @At("RETURN"))
	private void minehouseSpace$face(float partialTicks, CallbackInfo ci) {
		if (entity == null || entity.isPassenger() || !WalkView.cameraTurned(entity)) {
			return;
		}
		Quaternionf turn = WalkView.camera(entity);
		rotation.premul(turn);
		FORWARDS.rotate(rotation, forwards);
		UP.rotate(rotation, up);
		LEFT.rotate(rotation, left);
		matrixPropertiesDirty |= 3;
		Vec3 at = WalkView.eye(entity, partialTicks, net.minecraft.util.Mth.lerp(partialTicks, eyeHeightOld, eyeHeight), turn);
		if (detached) {
			at = at.add(forwards.x() * -4.0, forwards.y() * -4.0, forwards.z() * -4.0);
		}
		setPosition(at);
	}
}
