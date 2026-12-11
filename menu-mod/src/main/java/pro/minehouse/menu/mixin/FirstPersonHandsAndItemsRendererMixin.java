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
import com.mojang.math.Axis;
import net.minecraft.util.Mth;
import pro.minehouse.menu.wardrobe.FirstPersonElementals;
import pro.minehouse.menu.wardrobe.PetCarry;
import pro.minehouse.menu.wardrobe.PunchyHandCompat;

@Mixin(FirstPersonHandsAndItemsRenderer.class)
abstract class FirstPersonHandsAndItemsRendererMixin {
	@Shadow @Final private Minecraft minecraft;

	// Wrap the entire call so Punchy's HEAD injection sees the same collector as vanilla.
	@WrapMethod(method = "submitHandsWithItems")
	private void minehouse$legacyPunchyHands(float partialTick, PoseStack pose, SubmitNodeCollector nodes,
			PlayerRenderState player, FirstPersonHandsAndItemsRenderState hands, Operation<Void> original) {
		PunchyHandCompat.frame(pro.minehouse.menu.wardrobe.FirstPersonElementals.worn());
		if (PetCarry.firstPerson()) {
			minehouse$carryArms(pose, nodes, player, hands);
			return;
		}
		original.call(partialTick, pose, PunchyHandCompat.observeLegacyArms(minecraft, nodes), player, hands);
	}

	@Shadow
	private void renderMapHand(PoseStack pose, SubmitNodeCollector nodes, int light, HumanoidArm arm, PlayerRenderState player) {
	}

	/**
	 * Your own pet in your arms (PetCarry): no held items, both bare arms from the bottom of the
	 * screen reaching under the pet, like the two-handed map, swaying with the pet.
	 */
	private void minehouse$carryArms(PoseStack pose, SubmitNodeCollector nodes, PlayerRenderState player, FirstPersonHandsAndItemsRenderState hands) {
		var avatar = player.avatarRenderState;
		if (avatar == null || avatar.isInvisible) {
			return;
		}
		pose.pushPose();
		// The same sway as the pet (PetCarry.sway), turned about the eye: the arms stay in it.
		pose.translate(PetCarry.swayX(), PetCarry.swayY(), -PetCarry.swayZ());
		pose.rotateDegrees(Axis.YP, -PetCarry.swayYaw());
		pose.rotateDegrees(Axis.XP, -PetCarry.swayPitch());
		pose.translate(0, PetCarry.ARMS_Y + Mth.sin(avatar.ageInTicks * .09F) * .006F, PetCarry.ARMS_Z);
		pose.rotateDegrees(Axis.XP, PetCarry.ARMS_TILT);
		for (HumanoidArm arm : HumanoidArm.values()) {
			// Closer together than for a map: the hands meet under the pet.
			pose.pushPose();
			pose.translate(arm == HumanoidArm.RIGHT ? -PetCarry.ARMS_IN : PetCarry.ARMS_IN, 0, 0);
			pose.rotateDegrees(Axis.YP, 90);
			renderMapHand(pose, nodes, avatar.lightCoords, arm, player);
			pose.popPose();
		}
		pose.popPose();
	}

	// The native hand path is shared with maps, so check the rendered stacks as well as the live inventory.
	@Inject(method = "renderPlayerHand", at = @At("TAIL"))
	private void minehouse$elementalSkinArm(PoseStack pose, SubmitNodeCollector nodes, int light,
			HumanoidArm arm, PlayerRenderState player, CallbackInfo ci) {
		FirstPersonElementals.skinArm(minecraft, player, arm, pose, nodes, light);
	}
}
