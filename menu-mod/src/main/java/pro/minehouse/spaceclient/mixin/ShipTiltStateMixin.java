package pro.minehouse.spaceclient.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import pro.minehouse.spaceclient.ShipTilted;

@Mixin(LivingEntityRenderState.class)
abstract class ShipTiltStateMixin implements ShipTilted {
	@Unique
	private org.joml.Quaternionf minehouseSpace$tilt;

	@Override
	public org.joml.Quaternionf minehouseSpace$tilt() {
		return minehouseSpace$tilt;
	}

	@Override
	public void minehouseSpace$setTilt(org.joml.Quaternionf tilt) {
		minehouseSpace$tilt = tilt;
	}
}
