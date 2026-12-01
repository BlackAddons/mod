package org.blackaddons.core.features.impl.visual.fme

import org.blackaddons.api.player.BlockFace
import org.blackaddons.api.world.BlockPos3

/** Inclusive world box between the two selection corners. */
internal data class FmeRegion(val minX: Int, val minY: Int, val minZ: Int, val maxX: Int, val maxY: Int, val maxZ: Int) {
    init {
        require(minX <= maxX && minY <= maxY && minZ <= maxZ) { "Inverted region" }
    }

    val sizeX: Int get() = maxX - minX + 1
    val sizeY: Int get() = maxY - minY + 1
    val sizeZ: Int get() = maxZ - minZ + 1
    val volume: Long get() = sizeX.toLong() * sizeY * sizeZ

    fun contains(x: Int, y: Int, z: Int): Boolean = x in minX..maxX && y in minY..maxY && z in minZ..maxZ

    companion object {
        fun of(a: BlockPos3, b: BlockPos3) = FmeRegion(
            minOf(a.x, b.x), minOf(a.y, b.y), minOf(a.z, b.z),
            maxOf(a.x, b.x), maxOf(a.y, b.y), maxOf(a.z, b.z),
        )
    }
}

/** The horizontal face a yaw looks at, the way vanilla's F3 reads it (0 = south, 90 = west). */
internal fun horizontalFacing(yaw: Float): BlockFace = when (Math.floorMod(Math.round(yaw / 90f), 4)) {
    0 -> BlockFace.SOUTH
    1 -> BlockFace.WEST
    2 -> BlockFace.NORTH
    else -> BlockFace.EAST
}
