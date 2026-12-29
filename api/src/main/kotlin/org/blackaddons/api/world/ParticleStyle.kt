package org.blackaddons.api.world

import java.awt.Color

/** How a spawned particle moves and looks. Null keeps whatever the game does. */
data class ParticleStyle(
    /** Blocks per tick. */
    val velocity: Vec3d? = null,
    /** Pulls [velocity] down every tick. Below 0 floats up. */
    val gravity: Double = 0.0,
    /** How much speed is left after each tick. 1 never slows down. */
    val friction: Double = 0.98,
    /** Whether blocks stop it. */
    val collides: Boolean? = null,
    val lifetimeTicks: Int? = null,
    val scale: Float = 1f,
    /** Tints the texture, can be see-through. */
    val color: Color? = null,
)
