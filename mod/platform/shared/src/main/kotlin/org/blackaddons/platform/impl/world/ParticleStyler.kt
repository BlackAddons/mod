package org.blackaddons.platform.impl.world

import net.minecraft.client.particle.Particle
import net.minecraft.client.particle.SingleQuadParticle
import net.minecraft.client.particle.SingleQuadParticle.Layer
import org.blackaddons.api.world.ParticleStyle
import org.blackaddons.platform.mixin.render.ParticleAccessor
import org.blackaddons.platform.mixin.render.SingleQuadParticleAccessor

interface StyledParticle {
    fun getBlackaddonsStyler(): ParticleStyler?
    fun setBlackaddonsStyler(styler: ParticleStyler?)
}

class ParticleStyler(private val particle: Particle, private val style: ParticleStyle) {

    private val access = particle as ParticleAccessor
    private var velocity = style.velocity
    private var age = 0

    init {
        style.collides?.let(access::setHasPhysics)
        style.lifetimeTicks?.let(particle::setLifetime)
        if (style.scale != 1f) particle.scale(style.scale)
        paint()
    }

    fun tick(ownTick: Runnable) {
        val x = access.x
        val y = access.y
        val z = access.z
        if (velocity != null) particle.setParticleSpeed(0.0, 0.0, 0.0)
        ownTick.run()
        keepAlive()
        paint()
        moveFrom(x, y, z)
    }

    private fun keepAlive() {
        val lifetime = style.lifetimeTicks ?: return
        if (++age >= lifetime) particle.remove()
        else if (!access.isOnGround) access.setRemoved(false)
    }

    private fun moveFrom(x: Double, y: Double, z: Double) {
        val speed = velocity ?: return
        particle.setPos(x, y, z)
        access.setXo(x)
        access.setYo(y)
        access.setZo(z)
        val vy = speed.y - style.gravity
        particle.move(speed.x, vy, speed.z)
        velocity = speed.copy(x = speed.x * style.friction, y = vy * style.friction, z = speed.z * style.friction)
    }

    private fun paint() {
        val color = style.color ?: return
        if (particle !is SingleQuadParticle) return
        particle.setColor(color.red / 255f, color.green / 255f, color.blue / 255f)
        (particle as SingleQuadParticleAccessor).baSetAlpha(color.alpha / 255f)
    }

    fun layer(own: Layer): Layer = when {
        (style.color?.alpha ?: 255) == 255 -> own
        own == Layer.OPAQUE -> Layer.TRANSLUCENT
        own == Layer.OPAQUE_ITEMS -> Layer.TRANSLUCENT_ITEMS
        own == Layer.OPAQUE_TERRAIN -> Layer.TRANSLUCENT_TERRAIN
        else -> own
    }
}
