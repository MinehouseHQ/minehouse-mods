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
import pro.minehouse.spaceclient.ShipClient;

/**
 * Riding a ship, the player turns along with it before the camera takes their view; at the helm the
 * view is the ship's own, turned with it all the way round (pitch and roll too).
 */
@Mixin(Camera.class)
public abstract class ShipCameraMixin {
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
	protected abstract void setPosition(Vec3 position);

	@Inject(method = "alignWithEntity(F)V", at = @At("HEAD"))
	private void minehouseSpace$followShip(float partialTicks, CallbackInfo ci) {
		if (entity != null) {
			ShipClient.followTurn(entity, partialTicks);
		}
	}

	@Inject(method = "alignWithEntity(F)V", at = @At("RETURN"))
	private void minehouseSpace$pilotView(float partialTicks, CallbackInfo ci) {
		Vec3[] eye = new Vec3[1];
		Quaternionf view = entity == null ? null : ShipClient.pilotView(partialTicks, eye);
		if (view == null) {
			return;
		}
		rotation.set(view);
		FORWARDS.rotate(rotation, forwards);
		UP.rotate(rotation, up);
		LEFT.rotate(rotation, left);
		matrixPropertiesDirty |= 3;
		Vec3 at = eye[0];
		if (detached) {
			// Behind the pilot, turned as the ship is.
			at = at.add(forwards.x() * -4.0, forwards.y() * -4.0, forwards.z() * -4.0);
		}
		setPosition(at);
	}
}
