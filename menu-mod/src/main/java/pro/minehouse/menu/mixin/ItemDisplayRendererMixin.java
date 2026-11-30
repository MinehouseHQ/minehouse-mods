package pro.minehouse.menu.mixin;

import net.minecraft.client.renderer.entity.state.ItemDisplayEntityRenderState;
import net.minecraft.client.renderer.item.ItemModelResolver;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Avatar;
import net.minecraft.world.entity.Display;
import net.minecraft.world.item.ItemDisplayContext;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import pro.minehouse.menu.wardrobe.FrameBlend;
import pro.minehouse.menu.wardrobe.FlightPetLayer;

/** A pet's frames from the server, drawn blended like the rest of the cosmetics (see FrameBlend.pet). */
@Mixin(targets = "net.minecraft.client.renderer.entity.DisplayRenderer$ItemDisplayRenderer")
public abstract class ItemDisplayRendererMixin {
	@Shadow @Final private ItemModelResolver itemModelResolver;

	@Inject(method = "extractRenderState(Lnet/minecraft/world/entity/Display$ItemDisplay;Lnet/minecraft/client/renderer/entity/state/ItemDisplayEntityRenderState;F)V",
			at = @At("TAIL"))
	private void minehouse$blendPet(Display.ItemDisplay display, ItemDisplayEntityRenderState state, float partialTick, CallbackInfo ci) {
		// Spawn metadata can arrive one frame before Display.tick creates its render cache.
		// Initialize only this extracted state; never tick or mutate the world entity from rendering.
		if (FlightPetLayer.needsInitialNativeState(display)) {
			state.renderState = ((DisplayRenderStateAccess) display).minehouse$freshRenderState();
			itemModelResolver.updateForNonLiving(state.item, display.getItemStack(), ItemDisplayContext.FIXED, display);
		}
		if (FlightPetLayer.markNativeDisplay(display, state) && display.getVehicle() instanceof Avatar owner) {
			// The synced transform is seat-relative. Follow the wearer both before and after the
			// first display tick: the display's previous position can still be its spawn position.
			var attachment = owner.getPassengerRidingPosition(display).subtract(owner.position())
					.subtract(display.getVehicleAttachmentPoint(owner));
			state.x = Mth.lerp((double) partialTick, owner.xOld, owner.getX()) + attachment.x;
			state.y = Mth.lerp((double) partialTick, owner.yOld, owner.getY()) + attachment.y;
			state.z = Mth.lerp((double) partialTick, owner.zOld, owner.getZ()) + attachment.z;
		}

		FrameBlend.pet(display, state.item);
		// In the fitting room the drag turns your pet like it turns you.
		state.entityYRot += pro.minehouse.menu.wardrobe.WardrobeCamera.petTurn(display);
		// A carried pet sits in its owner's hands as drawn this frame, not where the server last put it.
		pro.minehouse.menu.wardrobe.PetCarry.place(display, state, partialTick);
	}
}
