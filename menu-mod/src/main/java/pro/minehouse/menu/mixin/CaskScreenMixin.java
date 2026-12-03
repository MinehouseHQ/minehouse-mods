package pro.minehouse.menu.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.MenuScreens;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.MenuType;

import pro.minehouse.menu.wardrobe.CaskScreen;
import pro.minehouse.menu.wardrobe.CaskWindow;

/** The chest window the brewery server announced as a cask opens as the barrel in a cellar, not as the grey chest. */
@Mixin(MenuScreens.class)
public abstract class CaskScreenMixin {
	@Inject(method = "create", at = @At("HEAD"), cancellable = true)
	private static <T extends AbstractContainerMenu> void minehouse$cask(MenuType<T> type, Minecraft minecraft, int containerId, Component title,
			CallbackInfo ci) {
		if (minecraft.player == null || !CaskWindow.take()) {
			return;
		}
		if (type.create(containerId, minecraft.player.getInventory()) instanceof ChestMenu menu && (menu.getRowCount() == 1 || menu.getRowCount() == 3)) {
			minecraft.player.containerMenu = menu;
			minecraft.gui.setScreen(new CaskScreen(menu, minecraft.player.getInventory(), title, CaskWindow.sky()));
			ci.cancel();
		}
	}
}
