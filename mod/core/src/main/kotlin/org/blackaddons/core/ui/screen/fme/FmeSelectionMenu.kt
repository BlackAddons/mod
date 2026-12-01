package org.blackaddons.core.ui.screen.fme

import org.blackaddons.api.ui.icon.LucideIcons
import org.blackaddons.api.ui.screen.ContextMenu
import org.blackaddons.api.ui.screen.UiManager
import org.blackaddons.api.util.I18n
import org.blackaddons.api.util.formatGrouped
import org.blackaddons.api.world.BlockPos3
import org.blackaddons.core.features.impl.visual.fme.*
import org.blackaddons.core.ui.screen.fme.FmeBlockBrowser.Companion.displayName

/** What Edit Mode can do with the selection, opened over the world. */
internal object FmeSelectionMenu {
    private val tr = I18n.scope("blackaddons.fme")

    /** Centered, since the cursor is still on the crosshair. */
    fun openInWorld() = UiManager.push(ContextMenu(entries(), UiManager.screenWidth / 2f, UiManager.screenHeight / 2f))

    private fun entries(): List<ContextMenu.Entry> = buildList {
        val region = Fme.selection.region
        val target = Fme.lookedAtRealBlock()
        val name = target?.let { displayName(it.blockId) }
        if (region == null) add(ContextMenu.Item(tr("menu_select_hint", "Shift+left/right-click two corners to select"), enabled = false) {})
        add(ContextMenu.Item(tr("menu_fill", "Fill selection..."), LucideIcons.pencil, enabled = region != null) { openFill() })
        add(ContextMenu.Item(
            if (name != null) tr("menu_replace_named", "Replace %s in selection...", name) else tr("menu_replace", "Replace in selection..."),
            LucideIcons.actions,
            enabled = region != null && target != null,
        ) { target?.let { openReplace(it.blockId) } })
        add(ContextMenu.Item(
            if (name != null) tr("menu_flood_named", "Flood fill %s...", name) else tr("menu_flood", "Flood fill..."),
            LucideIcons.sparkles,
            enabled = target != null,
        ) { target?.let { openFlood(it.pos, it.blockId) } })
        add(ContextMenu.Item(tr("menu_restore", "Restore selection"), LucideIcons.rotateCcw, enabled = region != null) { Fme.restoreSelection() })
        add(ContextMenu.Separator)
        val clipboard = Fme.selection.clipboard != null
        add(ContextMenu.Item(tr("menu_copy", "Copy selection"), LucideIcons.copy, enabled = region != null) { Fme.copySelection() })
        add(ContextMenu.Item(tr("menu_paste", "Paste at selection"), LucideIcons.clipboardPaste, enabled = clipboard && Fme.selection.pos1 != null) {
            Fme.pasteAtSelection()
        })
        add(ContextMenu.Item(tr("menu_rotate", "Turn clipboard right"), LucideIcons.rotateCw, enabled = clipboard) { Fme.rotateClipboard(1) })
        add(ContextMenu.Item(tr("menu_mirror", "Mirror clipboard left to right"), enabled = clipboard) { Fme.mirrorClipboard() })
        add(ContextMenu.Separator)
        add(ContextMenu.Item(tr("menu_deselect", "Clear selection"), LucideIcons.circleX, enabled = Fme.selection.pos1 != null || Fme.selection.pos2 != null) {
            Fme.clearSelection()
        })
    }

    /** The editor's selected block, which every mix starts from. */
    private fun startingMix() = FmePattern(listOf(FmePatternEntry(Fme.selectedBlockId(), Fme.selectedProperties())), seed = System.nanoTime())

    private fun openFill() {
        val region = Fme.requireSelection() ?: return
        UiManager.push(FmeMixModal(
            tr("fill_title", "Fill selection"),
            startingMix(),
            tr("fill_info", "Covers all %s blocks of the selection, air too.", region.volume.formatGrouped()),
        ) { Fme.fillSelection(it) })
    }

    private fun openReplace(blockId: String) {
        val region = Fme.requireSelection() ?: return
        UiManager.push(FmeMixModal(
            tr("replace_title", "Replace %s", displayName(blockId)),
            startingMix(),
            tr("replace_info", "Changes only the real %s in the selection (up to %s blocks).", displayName(blockId), region.volume.formatGrouped()),
        ) { Fme.replaceInSelection(FmePatternEntry(blockId), it) })
    }

    private fun openFlood(start: BlockPos3, blockId: String) {
        val name = displayName(blockId)
        val info = if (Fme.selection.region?.contains(start.x, start.y, start.z) == true) {
            tr("flood_info_selection", "Starts at the %s you look at and spreads to every %s touching it, face to face, without leaving the selection.", name, name)
        } else {
            tr("flood_info_world", "Starts at the %s you look at and spreads to every %s touching it, face to face, as far as the loaded world goes.", name, name)
        }
        UiManager.push(FmeMixModal(tr("flood_title", "Flood fill %s", name), startingMix(), info) { Fme.floodFill(start, it) })
    }
}
