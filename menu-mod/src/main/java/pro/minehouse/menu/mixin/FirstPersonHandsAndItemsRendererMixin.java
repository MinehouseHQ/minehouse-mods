package pro.minehouse.menu.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.FirstPersonHandsAndItemsRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.FirstPersonHandsAndItemsRenderState;
import net.minecraft.client.renderer.state.level.PlayerRenderState;
import net.minecraft.world.entity.HumanoidArm;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import pro.minehouse.menu.wardrobe.FirstPersonElementals;
import pro.minehouse.menu.wardrobe.PunchyHandCompat;

@Mixin(FirstPersonHandsAndItemsRenderer.class)
abstract class FirstPersonHandsAndItemsRendererMixin {
	@Shadow @Final private Minecraft minecraft;

	// Wrap the entire call so Punchy's HEAD injection sees the same collector as vanilla.
	@WrapMethod(method = "submitHandsWithItems")
	private void minehouse$legacyPunchyHands(float partialTick, PoseStack pose, SubmitNodeCollector nodes,
			PlayerRenderState player, FirstPersonHandsAndItemsRenderState hands, Operation<Void> original) {
		original.call(partialTick, pose, PunchyHandCompat.observeLegacyArms(minecraft, nodes), player, hands);
	}

	// The native hand path is shared with maps, so check the rendered stacks as well as the live inventory.
	@Inject(method = "renderPlayerHand", at = @At("TAIL"))
	private void minehouse$elementalSkinArm(PoseStack pose, SubmitNodeCollector nodes, int light,
			HumanoidArm arm, PlayerRenderState player, CallbackInfo ci) {
		FirstPersonElementals.skinArm(minecraft, player, arm, pose, nodes, light);
	}
}
