package org.blackaddons.core.features.impl.visual.fme

/** Where one world cell is stored: its context, the stored x/z (room-local in dungeons) and the room's turn. */
internal data class FmeStoredCell(val context: FmeContext, val x: Int, val z: Int, val quarterTurns: Int)

/** What one cell gets drawn as: the edit's mix, or one fixed look (Paste). */
internal sealed interface FmeLook {
    data object Pattern : FmeLook
    data class Fixed(val entry: FmeClipEntry) : FmeLook
}

/**
 * Collects the cells of one selection edit, grouped by stored context, real source block and look, then turns them into
 * position rules. A real air cell becomes a visual block, like G in Edit Mode.
 */
internal class FmeEditBatch {
    private val groups = HashMap<FmeContext, HashMap<String, HashMap<FmeLook, FmeCells.Builder>>>()
    private val turns = HashMap<FmeContext, Int>()
    private val clears = HashMap<FmeContext, FmeCells.Builder>()

    var cells: Long = 0
        private set

    fun add(target: FmeStoredCell, y: Int, source: String, look: FmeLook) {
        turns[target.context] = target.quarterTurns
        groups.getOrPut(target.context, ::HashMap).getOrPut(source, ::HashMap).getOrPut(look, FmeCells::Builder).add(target.x, y, target.z)
        cells++
    }

    /** Drops the cell's edit instead of drawing anything, e.g. a visual block that a fill with air takes away. */
    fun clear(target: FmeStoredCell, y: Int) {
        clears.getOrPut(target.context, FmeCells::Builder).add(target.x, y, target.z)
        cells++
    }

    fun isEmpty(): Boolean = cells == 0L

    fun clearedCells(): Map<FmeContext, FmeCells> = clears.mapValues { it.value.build() }

    /**
     * [pattern] fills [FmeLook.Pattern] cells. [rotate] turns world-facing states into stored ones, the same call as
     * `Platform.world.rotateProperties`.
     */
    fun rules(
        profileId: String,
        pattern: FmePattern?,
        preserveShape: Boolean?,
        now: Long,
        rotate: (String, Map<String, String>, Int) -> Map<String, String>,
    ): List<FmePositionRule> = buildList {
        groups.forEach { (context, sources) ->
            val back = -(turns[context] ?: 0)
            sources.forEach { (source, looks) ->
                looks.forEach { (look, builder) ->
                    val cells = builder.build()
                    if (cells.isEmpty()) return@forEach
                    val base = FmeRuleKey(
                        profileId = profileId, scope = context.scope, scopeKey = context.key,
                        sourceBlockId = source, blockId = FME_AIR, ghost = source == FME_AIR,
                        preserveShape = preserveShape,
                    )
                    val key = when (look) {
                        is FmeLook.Fixed -> base.copy(
                            blockId = look.entry.blockId,
                            properties = rotate(look.entry.blockId, look.entry.properties, back),
                            tintRgb = look.entry.tintRgb,
                        )
                        FmeLook.Pattern -> {
                            val stored = pattern?.mapEntries { it.copy(properties = rotate(it.blockId, it.properties, back)) } ?: return@forEach
                            val first = stored.entries.first()
                            base.copy(blockId = first.blockId, properties = first.properties, pattern = stored.takeUnless { it.isPlain })
                        }
                    }
                    add(FmePositionRule(key, cells, now))
                }
            }
        }
    }
}
