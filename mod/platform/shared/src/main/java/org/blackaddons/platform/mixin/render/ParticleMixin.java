package org.blackaddons.platform.mixin.render;

import net.minecraft.client.particle.Particle;
import org.blackaddons.platform.impl.world.ParticleStyler;
import org.blackaddons.platform.impl.world.StyledParticle;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(Particle.class)
public abstract class ParticleMixin implements StyledParticle {

    @Unique private ParticleStyler blackaddons$styler;

    @Override
    public ParticleStyler getBlackaddonsStyler() {
        return blackaddons$styler;
    }

    @Override
    public void setBlackaddonsStyler(ParticleStyler styler) {
        this.blackaddons$styler = styler;
    }
}
