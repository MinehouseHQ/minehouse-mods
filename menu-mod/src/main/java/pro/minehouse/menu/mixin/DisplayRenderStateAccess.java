package pro.minehouse.menu.mixin;

import net.minecraft.world.entity.Display;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(Display.class)
public interface DisplayRenderStateAccess {
	@Invoker("createFreshRenderState")
	Display.RenderState minehouse$freshRenderState();
}