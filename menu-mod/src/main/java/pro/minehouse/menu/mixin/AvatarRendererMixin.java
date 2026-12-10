package pro.minehouse.menu.mixin;

import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.world.entity.Avatar;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import pro.minehouse.menu.wardrobe.PetPat;
import pro.minehouse.menu.wardrobe.WardrobeSelf;

/** Puts your own cosmetics on you in third person (see WardrobeSelf); crouches a player stroking a pet (PetPat). */
@Mixin(AvatarRenderer.class)
public abstract class AvatarRendererMixin {
	@Inject(method = "extractRenderState(Lnet/minecraft/world/entity/Avatar;Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;F)V", at = @At("TAIL"))
	private void minehouse$cosmetics(Avatar avatar, AvatarRenderState state, float partialTick, CallbackInfo ci) {
		// Before the cosmetics: a player carrying a pet turns the body with the head.
		pro.minehouse.menu.wardrobe.PetCarry.extract(state);
		var pulse = pro.minehouse.menu.wardrobe.ElementalSkinTexture.KIND;
		state.setData(pulse, null);
		WardrobeSelf.extract(avatar, state);
		String kind = state.getData(pulse);
		if (kind != null) pro.minehouse.menu.wardrobe.ElementalSkinTexture.apply(
				net.minecraft.client.Minecraft.getInstance(), state, kind, avatar.level().getGameTime(), partialTick);
		PetPat.extract(avatar, state);
	}
}
