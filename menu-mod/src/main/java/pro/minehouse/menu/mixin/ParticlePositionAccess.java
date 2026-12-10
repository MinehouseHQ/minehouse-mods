package pro.minehouse.menu.mixin;

import net.minecraft.client.particle.Particle;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(Particle.class)
public interface ParticlePositionAccess {
	@Accessor("xo") void minehouse$setOldX(double x);
	@Accessor("yo") void minehouse$setOldY(double y);
	@Accessor("zo") void minehouse$setOldZ(double z);
}
