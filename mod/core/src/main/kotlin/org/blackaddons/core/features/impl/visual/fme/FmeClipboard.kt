package org.blackaddons.core.features.impl.visual.fme

import org.blackaddons.api.world.BlockPos3

/** One copied look: the drawn block, its state and tint. */
internal data class FmeClipEntry(val blockId: String, val properties: Map<String, String>, val tintRgb: Int = DEFAULT_TINT_RGB)

/**
 * What Copy saw, as offsets from the selection's lowest corner. Air is never stored, so Paste leaves what is already there.
 * [palette] indexes are per cell, in the order of [offsets] (x, y, z triples).
 */
internal class FmeClipboard(val palette: List<FmeClipEntry>, private val offsets: IntArray, private val entries: IntArray) {
    init {
        require(offsets.size == entries.size * 3) { "${offsets.size} offsets for ${entries.size} cells" }
    }

    val size: Int get() = entries.size

    val isEmpty: Boolean get() = entries.isEmpty()

    inline fun forEach(action: (dx: Int, dy: Int, dz: Int, entry: Int) -> Unit) {
        for (index in 0 until size) action(dx(index), dy(index), dz(index), entry(index))
    }

    fun dx(index: Int): Int = offsets[index * 3]
    fun dy(index: Int): Int = offsets[index * 3 + 1]
    fun dz(index: Int): Int = offsets[index * 3 + 2]
    fun entry(index: Int): Int = entries[index]

    /** Offsets that Paste would cover from [origin]. Null when empty. */
    fun bounds(origin: BlockPos3): FmeRegion? {
        if (isEmpty) return null
        var minX = Int.MAX_VALUE
        var minY = Int.MAX_VALUE
        var minZ = Int.MAX_VALUE
        var maxX = Int.MIN_VALUE
        var maxY = Int.MIN_VALUE
        var maxZ = Int.MIN_VALUE
        forEach { dx, dy, dz, _ ->
            minX = minOf(minX, dx)
            minY = minOf(minY, dy)
            minZ = minOf(minZ, dz)
            maxX = maxOf(maxX, dx)
            maxY = maxOf(maxY, dy)
            maxZ = maxOf(maxZ, dz)
        }
        return FmeRegion(origin.x + minX, origin.y + minY, origin.z + minZ, origin.x + maxX, origin.y + maxY, origin.z + maxZ)
    }

    /** Clockwise seen from above, the way the game turns structures. */
    fun rotated(quarterTurns: Int, rotateState: (String, Map<String, String>, Int) -> Map<String, String>): FmeClipboard {
        val turns = Math.floorMod(quarterTurns, 4)
        if (turns == 0) return this
        val next = offsets.copyOf()
        for (index in 0 until size) {
            var x = dx(index)
            var z = dz(index)
            repeat(turns) {
                val turnedX = -z
                z = x
                x = turnedX
            }
            next[index * 3] = x
            next[index * 3 + 2] = z
        }
        return FmeClipboard(palette.map { it.copy(properties = rotateState(it.blockId, it.properties, turns)) }, next, entries)
    }

    /** [alongX] flips east and west, otherwise north and south. */
    fun flipped(alongX: Boolean, mirrorState: (String, Map<String, String>, Boolean) -> Map<String, String>): FmeClipboard {
        val next = offsets.copyOf()
        val axis = if (alongX) 0 else 2
        for (index in 0 until size) next[index * 3 + axis] = -next[index * 3 + axis]
        return FmeClipboard(palette.map { it.copy(properties = mirrorState(it.blockId, it.properties, alongX)) }, next, entries)
    }

    class Builder(private val origin: BlockPos3) {
        private val palette = ArrayList<FmeClipEntry>()
        private val slots = HashMap<FmeClipEntry, Int>()
        private var offsets = IntArray(INITIAL * 3)
        private var entries = IntArray(INITIAL)
        private var size = 0

        fun add(x: Int, y: Int, z: Int, entry: FmeClipEntry) {
            if (size == entries.size) {
                entries = entries.copyOf(size * 2)
                offsets = offsets.copyOf(size * 6)
            }
            offsets[size * 3] = x - origin.x
            offsets[size * 3 + 1] = y - origin.y
            offsets[size * 3 + 2] = z - origin.z
            entries[size] = slots.getOrPut(entry) { palette.size.also { palette += entry } }
            size++
        }

        fun build(): FmeClipboard = FmeClipboard(palette.toList(), offsets.copyOf(size * 3), entries.copyOf(size))

        private companion object {
            const val INITIAL = 256
        }
    }
}
