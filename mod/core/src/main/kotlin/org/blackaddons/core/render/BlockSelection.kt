package org.blackaddons.core.render

import org.blackaddons.api.Platform
import org.blackaddons.api.world.BlockPos3
import org.blackaddons.api.world.Box3d
import java.awt.Color

/** A selection between two corner blocks: the box over both with its size above, and each corner outlined. */
internal fun drawBlockSelection(pos1: BlockPos3?, pos2: BlockPos3?) {
    val renderer = Platform.worldRenderer
    if (pos1 != null && pos2 != null) {
        val (min, max) = Box3d.covering(pos1, pos2)
        renderer.boxEdges(
            min.x - SELECTION_PAD, min.y - SELECTION_PAD, min.z - SELECTION_PAD,
            max.x + SELECTION_PAD, max.y + SELECTION_PAD, max.z + SELECTION_PAD,
            SELECTION_COLOR, thickness = 2f, throughBlocks = true,
        )
        renderer.text(
            "${(max.x - min.x).toInt()} x ${(max.y - min.y).toInt()} x ${(max.z - min.z).toInt()}",
            (min.x + max.x) / 2, max.y + 0.6, (min.z + max.z) / 2,
            SELECTION_COLOR,
        )
    }
    pos1?.let { drawCorner(it, CORNER_1_COLOR) }
    pos2?.let { drawCorner(it, CORNER_2_COLOR) }
}

private fun drawCorner(pos: BlockPos3, color: Color) = Platform.worldRenderer.boxEdges(
    pos.x - CORNER_PAD, pos.y - CORNER_PAD, pos.z - CORNER_PAD,
    pos.x + 1 + CORNER_PAD, pos.y + 1 + CORNER_PAD, pos.z + 1 + CORNER_PAD,
    color, thickness = 2.5f, throughBlocks = true,
)

private const val SELECTION_PAD = 0.01
private const val CORNER_PAD = 0.02
private val SELECTION_COLOR = Color(235, 235, 245, 220)
private val CORNER_1_COLOR = Color(90, 220, 130, 235)
private val CORNER_2_COLOR = Color(85, 165, 255, 235)
