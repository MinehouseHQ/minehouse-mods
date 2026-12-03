package pro.minehouse.menu.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

import net.minecraft.world.inventory.Slot;

/** Lets a window of our own put the slots where its picture has them (only the client's copy of the menu). */
@Mixin(Slot.class)
public interface SlotPlaceAccess {
	@Mutable
	@Accessor("x")
	void minehouse$setX(int x);

	@Mutable
	@Accessor("y")
	void minehouse$setY(int y);
}
