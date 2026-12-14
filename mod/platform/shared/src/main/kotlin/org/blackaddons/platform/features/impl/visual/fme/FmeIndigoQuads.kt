package org.blackaddons.platform.features.impl.visual.fme

import net.fabricmc.fabric.api.client.renderer.v1.mesh.MutableQuadView

/** FME on Indigo's block renderer, for 26.4's terrain renderer, which skips the base `transform` our hooks sit in. */
interface FmeIndigoQuads {
    /** Puts the block's FME texture on [quad], if it has one. */
    fun `blackaddons$retexture`(quad: MutableQuadView)

    /** [color] times the FME tint of the quad last retextured. */
    fun `blackaddons$tint`(color: Int): Int
}
