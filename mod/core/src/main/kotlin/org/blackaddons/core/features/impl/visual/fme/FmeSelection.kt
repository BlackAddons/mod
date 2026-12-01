package org.blackaddons.core.features.impl.visual.fme

import org.blackaddons.api.Platform
import org.blackaddons.api.input.Keys
import org.blackaddons.api.player.BlockFace
import org.blackaddons.api.skyblock.LocationUtils
import org.blackaddons.api.ui.toast.ToastKind
import org.blackaddons.api.ui.toast.Toasts
import org.blackaddons.api.util.I18n
import org.blackaddons.api.util.formatGrouped
import org.blackaddons.api.world.BlockPos3
import org.blackaddons.api.world.BlockTerrain
import org.blackaddons.api.world.TerrainSnapshot
import java.awt.Color
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource

/* The selection edits: Fill, Replace, Flood fill, Restore, Copy and Paste. Every edit is one undo step. */

/** Selection, clipboard and the running edit. The selection belongs to one world; the clipboard outlives it. */
internal class FmeSelectionState {
    var pos1: BlockPos3? = null
    var pos2: BlockPos3? = null
    var clipboard: FmeClipboard? = null
    var job: FmeTerrainJob? = null

    val region: FmeRegion?
        get() {
            val first = pos1 ?: return null
            val second = pos2 ?: return null
            return FmeRegion.of(first, second)
        }
}

private val tr = I18n.scope("blackaddons.fme")

internal fun Fme.blockLookup() = FmeBlockLookup(::isKnownBlock, Platform.world::blockStateProperties)

/** Null after telling the player what is wrong with [text]. */
internal fun Fme.patternOrNull(text: String): FmePattern? = when (val parsed = parseFmePattern(text, blockLookup(), seed = System.nanoTime())) {
    is FmeParsed.Ok -> parsed.value
    is FmeParsed.Error -> null.also { Toasts.show(parseProblemText(parsed), kind = ToastKind.ERROR) }
}

internal fun Fme.blockOrNull(text: String): FmePatternEntry? = when (val parsed = parseFmeBlock(text, blockLookup())) {
    is FmeParsed.Ok -> parsed.value
    is FmeParsed.Error -> null.also { Toasts.show(parseProblemText(parsed), kind = ToastKind.ERROR) }
}

internal fun parseProblemText(error: FmeParsed.Error): String = when (error.problem) {
    FmeParseProblem.EMPTY -> tr("pattern_empty", "Name at least one block.")
    FmeParseProblem.UNKNOWN_BLOCK -> tr("pattern_unknown_block", "There is no block called %s.", error.token)
    FmeParseProblem.BAD_WEIGHT -> tr("pattern_bad_weight", "%s needs a percent above 0, up to 100.", error.token)
    FmeParseProblem.BAD_STATE -> tr("pattern_bad_state", "%s is not a state that block has.", error.token)
    FmeParseProblem.OVER_100 -> tr("pattern_over_100", "The percents add up to more than 100, or leave nothing for the blocks without one.")
}

/** The block under the crosshair, visual blocks included; selecting reaches further than a click. */
internal fun Fme.lookedAtBlock(): BlockPos3? = worldEditor.pickTarget(SELECT_REACH)?.pos

/** The real block under the crosshair, which Replace and Flood fill start from. */
internal fun Fme.lookedAtRealBlock(): FmeWorldEditor.FmeTarget? = worldEditor.pickTarget(SELECT_REACH)?.takeUnless { it.ghost }

internal fun Fme.setCorner(first: Boolean, pos: BlockPos3?) {
    if (pos == null) {
        Toasts.show(tr("corner_no_target", "Look at a block first."), kind = ToastKind.ERROR)
        return
    }
    if (first) selection.pos1 = pos else selection.pos2 = pos
    val title = if (first) tr("corner_1_set", "Corner 1: %d, %d, %d", pos.x, pos.y, pos.z) else tr("corner_2_set", "Corner 2: %d, %d, %d", pos.x, pos.y, pos.z)
    Toasts.show(title, selection.region?.let(::regionSummary))
}

internal fun regionSummary(region: FmeRegion): String =
    tr("selection_size", "%d x %d x %d (%s blocks)", region.sizeX, region.sizeY, region.sizeZ, region.volume.formatGrouped())

internal fun Fme.clearSelection() {
    selection.pos1 = null
    selection.pos2 = null
}

internal fun Fme.requireSelection(): FmeRegion? = selection.region ?: null.also {
    Toasts.show(tr("selection_missing", "Select an area first: Shift+left-click and Shift+right-click two corners."), kind = ToastKind.ERROR)
}

/** Null after explaining why the active scope can't take edits here. */
private fun Fme.resolverOrNull(): FmeCellResolver? {
    val scope = activeScope()
    val location = worldEditor.currentLocationKey()
    val ready = when (scope) {
        FmeScope.GLOBAL -> false
        FmeScope.LOCATION -> location != null
        FmeScope.DUNGEON -> LocationUtils.inDungeon
    }
    if (!ready) {
        Toasts.show(tr("scope_unavailable", "The active FME edit scope is unavailable."), kind = ToastKind.ERROR)
        return null
    }
    return FmeCellResolver(scope, location, worldEditor::roomAt)
}

private fun Fme.jobBusy(): Boolean {
    if (selection.job == null) return false
    Toasts.show(tr("tool_busy", "An FME edit is still running."), kind = ToastKind.ERROR)
    return true
}

/** Draws [pattern] over every block of the selection, air included. */
internal fun Fme.fillSelection(pattern: FmePattern): Boolean =
    editSelection(pattern, only = null) { tr("filled_count", "Filled %s blocks", it.formatGrouped()) }

/** Draws [pattern] over the real blocks in the selection that are [source]. */
internal fun Fme.replaceInSelection(source: FmePatternEntry, pattern: FmePattern): Boolean =
    editSelection(pattern, only = source) { tr("replaced_blocks", "Replaced %s blocks", it.formatGrouped()) }

private fun Fme.editSelection(pattern: FmePattern, only: FmePatternEntry?, label: (Long) -> String): Boolean {
    val region = requireSelection() ?: return false
    if (jobBusy()) return false
    val resolver = resolverOrNull() ?: return false
    // Fill follows Edit Mode's Any Block mode; Replace names its block, so its rules always match that block.
    val sourceAny = only == null && isAnyBlockMode()
    val onlyAir = pattern.isPlain && pattern.entries.single().blockId == FME_AIR
    val batch = FmeEditBatch()
    val skipped = FmeSkipped()
    startJob(region.tiles(), onTile = { tile ->
        val sources = Array(tile.palette.size) { index ->
            val terrain = tile.palette[index]
            when {
                !terrain.isLoaded -> null
                only != null && !only.matches(terrain.blockId, terrain.properties) -> null
                terrain.blockId == FME_AIR -> FME_AIR
                sourceAny -> FME_ANY_SOURCE
                else -> terrain.blockId
            }
        }
        tile.forEachCell { x, y, z, index ->
            if (index == TerrainSnapshot.UNLOADED_INDEX) {
                skipped.unloaded++
                return@forEachCell
            }
            val source = sources[index] ?: return@forEachCell
            val target = resolver.resolve(x, y, z) ?: run {
                skipped.outside++
                return@forEachCell
            }
            // Air over air is nothing to draw, so only an old visual block there goes.
            if (onlyAir && source == FME_AIR) batch.clear(target, y) else batch.add(target, y, source, FmeLook.Pattern)
        }
    }) {
        commit(label(batch.cells), batch, pattern, skipped)
    }
    return true
}

/** Drops every FME edit inside the selection. Needs no world reads. */
internal fun Fme.restoreSelection(): Boolean {
    val region = requireSelection() ?: return false
    if (jobBusy()) return false
    val resolver = resolverOrNull() ?: return false
    cancelTintApply()
    val before = snapshot()
    val removed = resolver.cellsIn(region).entries.sumOf { (context, cells) -> replacements.removeCells(activeProfile().id, context, cells) }
    if (removed == 0) {
        Toasts.show(tr("restore_nothing", "No FME edits in the selection."))
        return false
    }
    finishEdit(before, tr("restored_count", "Restored %s blocks", removed.formatGrouped()))
    return true
}

/** Copies what is drawn in the selection, FME included, from its lowest corner. */
internal fun Fme.copySelection(): Boolean {
    val region = requireSelection() ?: return false
    if (jobBusy()) return false
    val clip = FmeClipboard.Builder(BlockPos3(region.minX, region.minY, region.minZ))
    val skipped = FmeSkipped()
    startJob(region.tiles(), onTile = { tile ->
        tile.forEachCell { x, y, z, index ->
            if (index == TerrainSnapshot.UNLOADED_INDEX) {
                skipped.unloaded++
                return@forEachCell
            }
            drawnLook(x, y, z, tile.palette[index])?.let { clip.add(x, y, z, it) }
        }
    }) {
        val copied = clip.build()
        if (copied.isEmpty) {
            Toasts.show(tr("copy_nothing", "Nothing to copy there, only air."), kind = ToastKind.ERROR)
            return@startJob
        }
        selection.clipboard = copied
        Toasts.show(tr("copied_count", "Copied %s blocks", copied.size.formatGrouped()), skipped.detail(), ToastKind.SUCCESS)
    }
    return true
}

/**
 * Pastes the clipboard with its lowest corner on the selection's (or on corner 1 alone), then selects what it pasted.
 * Air in the clipboard leaves the world alone.
 */
internal fun Fme.pasteAtSelection(): Boolean {
    val clipboard = selection.clipboard?.takeUnless { it.isEmpty } ?: run {
        Toasts.show(tr("clipboard_empty", "Copy something first."), kind = ToastKind.ERROR)
        return false
    }
    val anchor = selection.region?.let { BlockPos3(it.minX, it.minY, it.minZ) } ?: selection.pos1 ?: run {
        Toasts.show(tr("paste_no_corner", "Set corner 1 where the paste should start."), kind = ToastKind.ERROR)
        return false
    }
    if (jobBusy()) return false
    val resolver = resolverOrNull() ?: return false
    // Turning moves offsets below zero, so shift them back onto the anchor.
    val own = clipboard.bounds(BlockPos3(0, 0, 0)) ?: return false
    val origin = BlockPos3(anchor.x - own.minX, anchor.y - own.minY, anchor.z - own.minZ)
    val bounds = clipboard.bounds(origin) ?: return false
    val terrain = FmeTerrainTiles(bounds)
    val looks = clipboard.palette.map(FmeLook::Fixed)
    val sourceAny = isAnyBlockMode()
    startJob(bounds.tiles(), onTile = terrain::put) {
        val batch = FmeEditBatch()
        val skipped = FmeSkipped()
        clipboard.forEach { dx, dy, dz, entry ->
            val x = origin.x + dx
            val y = origin.y + dy
            val z = origin.z + dz
            val real = terrain[x, y, z]
            if (!real.isLoaded) {
                skipped.unloaded++
                return@forEach
            }
            val target = resolver.resolve(x, y, z) ?: run {
                skipped.outside++
                return@forEach
            }
            val source = when {
                real.blockId == FME_AIR -> FME_AIR
                sourceAny -> FME_ANY_SOURCE
                else -> real.blockId
            }
            batch.add(target, y, source, looks[entry])
        }
        selection.pos1 = BlockPos3(bounds.minX, bounds.minY, bounds.minZ)
        selection.pos2 = BlockPos3(bounds.maxX, bounds.maxY, bounds.maxZ)
        commit(tr("pasted_count", "Pasted %s blocks", batch.cells.formatGrouped()), batch, null, skipped)
    }
    return true
}

internal fun Fme.rotateClipboard(quarterTurns: Int): Boolean {
    val clipboard = selection.clipboard ?: return false.also { Toasts.show(tr("clipboard_empty", "Copy something first."), kind = ToastKind.ERROR) }
    selection.clipboard = clipboard.rotated(quarterTurns, Platform.world::rotateProperties)
    Toasts.show(tr("clipboard_rotated", "Clipboard turned %d degrees.", Math.floorMod(quarterTurns, 4) * 90), kind = ToastKind.SUCCESS)
    return true
}

/** Mirrors left to right as seen from where the player looks. */
internal fun Fme.mirrorClipboard(): Boolean {
    val clipboard = selection.clipboard ?: return false.also { Toasts.show(tr("clipboard_empty", "Copy something first."), kind = ToastKind.ERROR) }
    val facing = horizontalFacing(Platform.player.yaw)
    selection.clipboard = clipboard.flipped(alongX = facing == BlockFace.NORTH || facing == BlockFace.SOUTH, Platform.world::mirrorProperties)
    Toasts.show(tr("clipboard_mirrored", "Clipboard mirrored."), kind = ToastKind.SUCCESS)
    return true
}

/**
 * From the real block at [start], covers every block of the same type joined to it face to face. It stays inside the
 * selection when [start] is in it, else it runs until the loaded world or the profile's size ends it.
 */
internal fun Fme.floodFill(start: BlockPos3, pattern: FmePattern): Boolean {
    if (jobBusy()) return false
    val resolver = resolverOrNull() ?: return false
    val terrain = FmeLazyTerrain()
    val blockId = terrain[start.x, start.y, start.z].takeIf(BlockTerrain::isLoaded)?.blockId ?: run {
        Toasts.show(tr("fill_no_target", "Look at a real block to fill from."), kind = ToastKind.ERROR)
        return false
    }
    val bounds = selection.region?.takeIf { it.contains(start.x, start.y, start.z) }
    val flood = FmeFlood(bounds, start, FME_MAX_PROFILE_CELLS) { x, y, z -> terrain[x, y, z].blockId == blockId }
    val job = FmeTerrainJob { tr("flood_line", "Flood filling: %s blocks", flood.count.formatGrouped()) }
    selection.job = job
    fun step() {
        if (job.cancelled) return
        val until = TimeSource.Monotonic.markNow() + FLOOD_SLICE
        if (!flood.run { until.hasPassedNow() }) {
            job.step = Platform.scheduler.schedule(1) { step() }
            return
        }
        selection.job = null
        val batch = FmeEditBatch()
        val skipped = FmeSkipped()
        flood.cells().forEach { x, y, z ->
            val cell = resolver.resolve(x, y, z) ?: run {
                skipped.outside++
                return@forEach
            }
            batch.add(cell, y, if (blockId == FME_AIR) FME_AIR else if (isAnyBlockMode()) FME_ANY_SOURCE else blockId, FmeLook.Pattern)
        }
        if (flood.capped) skipped.capped = true
        commit(tr("flooded_count", "Flood filled %s blocks", batch.cells.formatGrouped()), batch, pattern, skipped)
    }
    step()
    return true
}

internal fun Fme.cancelSelectionJob() {
    val job = selection.job ?: return
    job.cancelled = true
    job.step?.cancel()
    selection.job = null
}

/** The look Copy keeps: the drawn replacement over the real block, or null for air. */
private fun Fme.drawnLook(x: Int, y: Int, z: Int, terrain: BlockTerrain): FmeClipEntry? {
    val isAir = terrain.blockId == FME_AIR
    val appearance = appearanceAt(x, y, z, terrain.blockId, isAir)
    return when {
        appearance == null -> if (isAir) null else FmeClipEntry(terrain.blockId, terrain.properties)
        appearance.blockId == FME_AIR -> null
        appearance.blockId == terrain.blockId -> FmeClipEntry(terrain.blockId, terrain.properties + appearance.properties, appearance.tintRgb)
        else -> FmeClipEntry(appearance.blockId, appearance.properties, appearance.tintRgb)
    }
}

private class FmeSkipped {
    var unloaded = 0L
    var outside = 0L
    var capped = false

    fun detail(): String? = listOfNotNull(
        tr("skipped_unloaded", "%s blocks weren't loaded.", unloaded.formatGrouped()).takeIf { unloaded > 0 },
        tr("skipped_outside", "%s blocks were outside scanned rooms.", outside.formatGrouped()).takeIf { outside > 0 },
        tr("flood_capped", "It stopped at %s blocks, the most one profile holds.", FME_MAX_PROFILE_CELLS.formatGrouped()).takeIf { capped },
    ).joinToString(" ").takeIf(String::isNotEmpty)
}

/** Reads one tile per client tick, then [finish]es on the tick of the last one. */
private fun Fme.startJob(tiles: List<FmeRegion>, onTile: (TerrainSnapshot) -> Unit, finish: () -> Unit) {
    var done = 0
    val job = FmeTerrainJob { tr("job_line", "Working: %d%%", if (tiles.isEmpty()) 100 else done * 100 / tiles.size) }
    selection.job = job
    fun step() {
        if (job.cancelled) return
        if (done < tiles.size) {
            val tile = tiles[done]
            val snapshot = Platform.world.snapshot(BlockPos3(tile.minX, tile.minY, tile.minZ), BlockPos3(tile.maxX, tile.maxY, tile.maxZ))
            if (snapshot == null) {
                selection.job = null
                return
            }
            onTile(snapshot)
            done++
        }
        if (done < tiles.size) {
            job.step = Platform.scheduler.schedule(1) { step() }
            return
        }
        selection.job = null
        finish()
    }
    step()
}

/** Applies [batch] as one undo step, unless the profile could no longer load all of it back. */
private fun Fme.commit(label: String, batch: FmeEditBatch, pattern: FmePattern?, skipped: FmeSkipped) {
    if (batch.isEmpty()) {
        Toasts.show(tr("edit_nothing", "Nothing in the selection matched."), skipped.detail())
        return
    }
    cancelTintApply()
    val start = snapshot()
    val profileId = activeProfile().id
    batch.clearedCells().forEach { (context, cells) -> replacements.removeCells(profileId, context, cells) }
    batch.rules(profileId, pattern, preserveShape = null, now = System.currentTimeMillis(), Platform.world::rotateProperties)
        .forEach(replacements::putRule)
    if (!fmeFitsInProfile(replacements.all(profileId))) {
        replacements.restore(start.replacements)
        Toasts.show(
            tr("edit_too_big", "That edit would make this profile too big to load back."),
            tr("edit_too_big_detail", "Remove some edits or use another profile."),
            ToastKind.ERROR,
        )
        return
    }
    finishEdit(start, label, skipped.detail())
}

private fun Fme.finishEdit(before: FmeSnapshot, label: String, detail: String? = null) {
    rules.invalidate()
    remember(before, label)
    persistReplacements()
    refreshRendering()
    Toasts.show(label, detail, ToastKind.SUCCESS)
}

/** Each cell of [this] with its palette index, y, then z, then x. */
private inline fun TerrainSnapshot.forEachCell(action: (x: Int, y: Int, z: Int, index: Int) -> Unit) {
    for (y in minY..maxY) for (z in minZ..maxZ) for (x in minX..maxX) action(x, y, z, paletteIndex(x, y, z))
}

internal const val SELECT_REACH = 64.0
/* One slice a tick keeps a big flood from freezing the game. */
private val FLOOD_SLICE = 25.milliseconds

/** The selection rows under the Edit Mode indicator. */
internal fun Fme.selectionLines(): List<String> = buildList {
    val region = selection.region
    add(if (region != null) regionSummary(region) else tr("corner_hint", "Shift+left/right-click: select corners"))
    selection.job?.let { add(it.status()) }
}

/** Shift with left or right click sets corner 1 or 2; false leaves the click to Edit Mode. */
internal fun Fme.handleSelectionClick(button: Int, shift: Boolean): Boolean {
    if (!shift || (button != Keys.MOUSE_LEFT && button != Keys.MOUSE_RIGHT)) return false
    setCorner(first = button == Keys.MOUSE_LEFT, lookedAtBlock())
    return true
}

/** The selection box with its corners and size, in Edit Mode only. */
internal fun Fme.renderSelection() {
    if (!editMode.value) return
    val renderer = Platform.worldRenderer
    selection.region?.let { region ->
        renderer.boxEdges(
            region.minX - SELECTION_PAD, region.minY - SELECTION_PAD, region.minZ - SELECTION_PAD,
            region.maxX + 1 + SELECTION_PAD, region.maxY + 1 + SELECTION_PAD, region.maxZ + 1 + SELECTION_PAD,
            SELECTION_COLOR, thickness = 2f, throughBlocks = true,
        )
        renderer.text(
            "${region.sizeX} x ${region.sizeY} x ${region.sizeZ}",
            (region.minX + region.maxX + 1) / 2.0, region.maxY + 1.6, (region.minZ + region.maxZ + 1) / 2.0,
            SELECTION_COLOR,
        )
    }
    selection.pos1?.let { renderCorner(it, CORNER_1_COLOR) }
    selection.pos2?.let { renderCorner(it, CORNER_2_COLOR) }
}

private fun renderCorner(pos: BlockPos3, color: Color) = Platform.worldRenderer.boxEdges(
    pos.x - CORNER_PAD, pos.y - CORNER_PAD, pos.z - CORNER_PAD,
    pos.x + 1 + CORNER_PAD, pos.y + 1 + CORNER_PAD, pos.z + 1 + CORNER_PAD,
    color, thickness = 2.5f, throughBlocks = true,
)

private const val SELECTION_PAD = 0.01
private const val CORNER_PAD = 0.02
private val SELECTION_COLOR = Color(235, 235, 245, 220)
private val CORNER_1_COLOR = Color(90, 220, 130, 235)
private val CORNER_2_COLOR = Color(85, 165, 255, 235)
