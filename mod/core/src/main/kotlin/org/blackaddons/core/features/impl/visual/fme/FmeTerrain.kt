package org.blackaddons.core.features.impl.visual.fme

import org.blackaddons.api.Platform
import org.blackaddons.api.host.Cancellation
import org.blackaddons.api.skyblock.DungeonGeometry
import org.blackaddons.api.util.packInts
import org.blackaddons.api.world.BlockPos3
import org.blackaddons.api.world.BlockTerrain
import org.blackaddons.api.world.TerrainSnapshot
import java.util.BitSet

/** Boxes of at most [TerrainSnapshot.MAX_CELLS], so each is one snapshot call; y, then z, then x. */
internal fun FmeRegion.tiles(): List<FmeRegion> = buildList {
    for (y in minY..maxY step FME_TILE_Y) for (z in minZ..maxZ step FME_TILE_XZ) for (x in minX..maxX step FME_TILE_XZ) {
        add(FmeRegion(x, y, z, minOf(x + FME_TILE_XZ - 1, maxX), minOf(y + FME_TILE_Y - 1, maxY), minOf(z + FME_TILE_XZ - 1, maxZ)))
    }
}

/** The snapshots of a region's [tiles], for edits that read cells out of order (Paste). */
internal class FmeTerrainTiles(private val region: FmeRegion) {
    private val countX = (region.sizeX + FME_TILE_XZ - 1) / FME_TILE_XZ
    private val countZ = (region.sizeZ + FME_TILE_XZ - 1) / FME_TILE_XZ
    private val countY = (region.sizeY + FME_TILE_Y - 1) / FME_TILE_Y
    private val tiles = arrayOfNulls<TerrainSnapshot>(countX * countY * countZ)

    fun put(snapshot: TerrainSnapshot) {
        tiles[index(snapshot.minX, snapshot.minY, snapshot.minZ)] = snapshot
    }

    operator fun get(x: Int, y: Int, z: Int): BlockTerrain {
        if (!region.contains(x, y, z)) return BlockTerrain.UNLOADED
        return tiles[index(x, y, z)]?.get(x, y, z) ?: BlockTerrain.UNLOADED
    }

    private fun index(x: Int, y: Int, z: Int): Int {
        val tx = (x - region.minX) / FME_TILE_XZ
        val ty = (y - region.minY) / FME_TILE_Y
        val tz = (z - region.minZ) / FME_TILE_XZ
        return (ty * countZ + tz) * countX + tx
    }
}

/** A running selection edit; [status] is its line under the Edit Mode indicator. */
internal class FmeTerrainJob(val status: () -> String) {
    var step: Cancellation? = null
    var cancelled = false
}

/**
 * Reads small tiles on first use, for flood fill, which finds its area as it goes. Only the most recent tiles stay,
 * since the fill front moves on and a big floor would otherwise hold every tile it crossed.
 */
internal class FmeLazyTerrain {
    private val tiles = object : LinkedHashMap<Long, TerrainSnapshot?>(MAX_TILES, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, TerrainSnapshot?>) = size > MAX_TILES
    }

    operator fun get(x: Int, y: Int, z: Int): BlockTerrain {
        val tx = Math.floorDiv(x, LAZY_TILE)
        val ty = Math.floorDiv(y, LAZY_TILE)
        val tz = Math.floorDiv(z, LAZY_TILE)
        val key = FmeCells.sectionKey(tx, ty, tz)
        // Not getOrPut: an unloaded tile is cached as null and must not be read again per cell.
        val tile = if (key in tiles) {
            tiles[key]
        } else {
            Platform.world.snapshot(
                BlockPos3(tx * LAZY_TILE, ty * LAZY_TILE, tz * LAZY_TILE),
                BlockPos3(tx * LAZY_TILE + LAZY_TILE - 1, ty * LAZY_TILE + LAZY_TILE - 1, tz * LAZY_TILE + LAZY_TILE - 1),
            ).also { tiles[key] = it }
        }
        return tile?.get(x, y, z) ?: BlockTerrain.UNLOADED
    }

    private companion object {
        const val LAZY_TILE = 32
        /* 64 KB each; a front across a 2,800 block floor touches a few hundred at once. */
        const val MAX_TILES = 1024
    }
}

/**
 * Six-way connected cells from [start] that [matches], inside [bounds] when there is one. [run] works until [pause]
 * says so and later picks up where it stopped; it ends once [limit] cells are in.
 */
internal class FmeFlood(
    private val bounds: FmeRegion?,
    start: BlockPos3,
    private val limit: Long = Long.MAX_VALUE,
    private val matches: (Int, Int, Int) -> Boolean,
) {
    private val found = FmeCells.Builder()
    private val seen = HashMap<Long, BitSet>()
    private var queue = IntArray(QUEUE)
    private var head = 0
    private var tail = 0

    var count = 0L
        private set
    val capped: Boolean get() = count >= limit
    val done: Boolean get() = head == tail || capped

    init {
        push(start.x, start.y, start.z)
    }

    /** True once finished; false when [pause] stopped it. */
    fun run(pause: () -> Boolean): Boolean {
        var steps = 0
        while (!done) {
            if ((++steps and PAUSE_CHECK_MASK) == 0 && pause()) return false
            val x = queue[head++]
            val y = queue[head++]
            val z = queue[head++]
            found.add(x, y, z)
            count++
            push(x + 1, y, z)
            push(x - 1, y, z)
            push(x, y + 1, z)
            push(x, y - 1, z)
            push(x, y, z + 1)
            push(x, y, z - 1)
        }
        return true
    }

    fun cells(): FmeCells = found.build()

    private fun push(x: Int, y: Int, z: Int) {
        if (bounds != null && !bounds.contains(x, y, z)) return
        val section = seen.getOrPut(FmeCells.sectionKey(x shr 4, y shr 4, z shr 4)) { BitSet(SECTION_CELLS) }
        val bit = FmeCells.cellIndex(x, y, z)
        if (section[bit]) return
        section.set(bit)
        if (!matches(x, y, z)) return
        if (tail + 3 > queue.size) {
            if (head > 0) {
                System.arraycopy(queue, head, queue, 0, tail - head)
                tail -= head
                head = 0
            }
            if (tail + 3 > queue.size) queue = queue.copyOf(queue.size * 2)
        }
        queue[tail++] = x
        queue[tail++] = y
        queue[tail++] = z
    }

    private companion object {
        const val QUEUE = 3 * 4096
        const val SECTION_CELLS = 16 * 16 * 16
        const val PAUSE_CHECK_MASK = 1023
    }
}

/**
 * Maps world cells to where the active scope stores them. Locations split the F7 boss by phase height; dungeon cells
 * go room-local, and cells outside a scanned room resolve to null.
 */
internal class FmeCellResolver(
    private val scope: FmeScope,
    private val location: String?,
    private val roomAt: (Int, Int) -> FmeResolvedRoom?,
) {
    private val phased = location != null && fmePositionLocations(location).size > 1
    private val contexts = HashMap<String, FmeContext>()
    private val columns = HashMap<Long, FmeStoredCell?>()
    private val fixed = location?.let { FmeContext(FmeScope.LOCATION, it) }

    fun resolve(x: Int, y: Int, z: Int): FmeStoredCell? = when (scope) {
        FmeScope.GLOBAL -> null
        FmeScope.LOCATION -> {
            val context = if (phased) {
                val key = fmeBossLocationKey(7, DungeonGeometry.f7Phase(y.toDouble()).number)
                contexts.getOrPut(key) { FmeContext(FmeScope.LOCATION, key) }
            } else {
                fixed
            }
            context?.let { FmeStoredCell(it, x, z, 0) }
        }
        FmeScope.DUNGEON -> {
            val column = packInts(x, z)
            if (column in columns) {
                columns[column]
            } else {
                val room = roomAt(x, z)
                val transform = room?.transform
                val cell = if (room == null || transform == null) {
                    null
                } else {
                    val (localX, localZ) = transform.toLocal(x, z)
                    FmeStoredCell(contexts.getOrPut(room.name) { FmeContext(FmeScope.DUNGEON, room.name) }, localX, localZ, transform.quarterTurns)
                }
                columns[column] = cell
                cell
            }
        }
    }

    /** Every stored context and its cells inside [region], for clearing it. Phased locations clear each phase. */
    fun cellsIn(region: FmeRegion): Map<FmeContext, FmeCells> = when (scope) {
        FmeScope.GLOBAL -> emptyMap()
        FmeScope.LOCATION -> location?.let { key ->
            val cells = FmeCells.Builder().addBox(region.minX, region.minY, region.minZ, region.maxX, region.maxY, region.maxZ).build()
            fmePositionLocations(key).associate { FmeContext(FmeScope.LOCATION, it) to cells }
        }.orEmpty()
        FmeScope.DUNGEON -> {
            val builders = HashMap<FmeContext, FmeCells.Builder>()
            for (z in region.minZ..region.maxZ) for (x in region.minX..region.maxX) {
                val cell = resolve(x, region.minY, z) ?: continue
                builders.getOrPut(cell.context, FmeCells::Builder).addBox(cell.x, region.minY, cell.z, cell.x, region.maxY, cell.z)
            }
            builders.mapValues { it.value.build() }
        }
    }
}

internal const val FME_TILE_XZ = 256
internal const val FME_TILE_Y = 16
