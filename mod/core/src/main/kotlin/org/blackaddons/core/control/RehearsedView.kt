package org.blackaddons.core.control

import org.blackaddons.api.world.Vec3d
import org.blackaddons.api.world.ViewAngles

/*
 * A view nobody looks through, for [AimControl.rehearse]: it stands still at the origin, and writes land at once, on
 * whole mouse steps as the game's do.
 */
class RehearsedView(override var viewYaw: Float, override var viewPitch: Float, override val turnStep: Float) : ViewPort {
    override val inWorld get() = true
    override val screenOpen get() = false
    override var silentYaw: Float? = null
        private set
    override var silentPitch: Float? = null
        private set
    override val eyePos = Vec3d(0.0, 0.0, 0.0)
    override val eyeVelocity = Vec3d(0.0, 0.0, 0.0)
    override val cursorX get() = 0.0
    override val cursorY get() = 0.0

    override fun setView(yaw: Float, pitch: Float) {
        viewYaw = ViewAngles.snap(viewYaw, ViewAngles.unwrap(yaw, near = viewYaw), turnStep)
        viewPitch = ViewAngles.snap(viewPitch, pitch, turnStep).coerceIn(-90f, 90f)
    }

    override fun setSilent(yaw: Float, pitch: Float) {
        silentYaw = yaw
        silentPitch = pitch
    }

    override fun clearSilent() {
        silentYaw = null
        silentPitch = null
    }

    override fun silentToView() {
        setView(silentYaw ?: return, silentPitch ?: viewPitch)
        clearSilent()
    }

    override fun anglesTo(point: Vec3d): Pair<Float, Float> = ViewAngles.between(eyePos, point)

    override fun execute(block: () -> Unit) = block()
}
