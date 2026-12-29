package org.blackaddons.platform.mixin.render;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleGroup;
import org.blackaddons.platform.impl.world.ParticleStyler;
import org.blackaddons.platform.impl.world.StyledParticle;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ParticleGroup.class)
public abstract class ParticleGroupMixin {

    @WrapOperation(
        method = "tickParticle",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/particle/Particle;tick()V")
    )
    private void blackaddons$tickStyled(Particle particle, Operation<Void> original) {
        ParticleStyler styler = ((StyledParticle) particle).getBlackaddonsStyler();
        if (styler == null) original.call(particle);
        else styler.tick(() -> original.call(particle));
    }
}
