package pro.minehouse.menu.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import pro.minehouse.menu.wardrobe.FlightPetSubmissions;

@Mixin(LevelRenderer.class)
abstract class LevelRendererMixin {
	@WrapMethod(method = "submitEntities")
	private void minehouse$resolveFlightPets(PoseStack pose, LevelRenderState level, SubmitNodeCollector collector, Operation<Void> original) {
		FlightPetSubmissions.submitEntities(level.entityRenderStates, collector, () -> original.call(pose, level, collector));
	}

	@WrapOperation(method = "submitEntities", at = @At(value = "INVOKE", target =
			"Lnet/minecraft/client/renderer/entity/EntityRenderDispatcher;submit(Lnet/minecraft/client/renderer/entity/state/EntityRenderState;Lnet/minecraft/client/renderer/state/level/CameraRenderState;DDDLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;)V"))
	private void minehouse$deferFlightDisplay(EntityRenderDispatcher dispatcher, EntityRenderState state, CameraRenderState camera,
			double x, double y, double z, PoseStack pose, SubmitNodeCollector collector, Operation<Void> original) {
		FlightPetSubmissions.submitEntity(state, pose, collector, saved -> original.call(dispatcher, state, camera, x, y, z, saved, collector));
	}
}
