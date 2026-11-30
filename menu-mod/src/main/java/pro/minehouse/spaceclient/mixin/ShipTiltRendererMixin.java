package pro.minehouse.spaceclient.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.mojang.blaze3d.vertex.PoseStack;

import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.world.entity.LivingEntity;
import pro.minehouse.spaceclient.ShipClient;
import pro.minehouse.spaceclient.ShipTilted;

/**
 * Riders of a ship turn with it seen from outside (Timur 30.11: in third person the player did not
 * turn with the ship): their model pitches and rolls about their feet as the ship does, and the
 * pilot's body faces along the nose.
 */
@Mixin(LivingEntityRenderer.class)
abstract class ShipTiltRendererMixin {
	@Inject(method = "extractRenderState(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;F)V",
			at = @At("RETURN"))
	private void minehouseSpace$tilt(LivingEntity entity, LivingEntityRenderState state, float partial, CallbackInfo ci) {
		org.joml.Quaternionf tilt = ShipClient.riderTilt(entity, partial);
		if (tilt == null) {
			tilt = pro.minehouse.spaceclient.WalkView.model(entity);
		}
		((ShipTilted) state).minehouseSpace$setTilt(tilt);
		float body = ShipClient.pilotBodyYaw(entity, partial);
		if (!Float.isNaN(body)) {
			state.bodyRot = body;
			state.yRot = 0;
			state.xRot = 0;
		}
	}

	@Inject(method = "setupRotations", at = @At("HEAD"))
	private void minehouseSpace$turn(LivingEntityRenderState state, PoseStack poseStack, float bodyRot, float scale, CallbackInfo ci) {
		org.joml.Quaternionf tilt = ((ShipTilted) state).minehouseSpace$tilt();
		if (tilt != null) {
			poseStack.rotate(tilt);
		}
	}
}
