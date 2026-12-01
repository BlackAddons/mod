package org.blackaddons.core.ui.screen.fme

import org.blackaddons.api.Platform
import org.blackaddons.api.ui.icon.LucideIcons
import org.blackaddons.api.ui.render.Render
import org.blackaddons.api.ui.screen.GridPicker
import org.blackaddons.api.ui.screen.ModalPanel
import org.blackaddons.api.ui.screen.UiManager
import org.blackaddons.api.ui.theme.Fonts
import org.blackaddons.api.ui.theme.TextStyle
import org.blackaddons.api.ui.theme.Theme
import org.blackaddons.api.ui.theme.Theme.withAlpha
import org.blackaddons.api.ui.widget.Button
import org.blackaddons.api.ui.widget.text.TextInput
import org.blackaddons.api.util.I18n
import org.blackaddons.core.features.impl.visual.fme.*
import org.blackaddons.core.ui.screen.fme.FmeBlockBrowser.Companion.displayName
import java.util.Locale

/**
 * The blocks behind Fill, Replace, Flood fill and Edit mix, each with an optional percent. Blocks without one share
 * what is left of 100, and whatever the percents leave keeps the real block.
 */
internal class FmeMixModal(
    title: String,
    initial: FmePattern,
    private val info: String,
    private val onApply: (FmePattern) -> Boolean,
) : ModalPanel(title) {

    private class Row(val entry: FmePatternEntry, val percent: TextInput)

    private val rows = ArrayList<Row>()
    private val addButton = widgets.add(Button(tr("mix_add", "+ Add block")) { pickBlock() })
    private val applyButton = widgets.add(Button(tr("apply_position", "Apply")) { apply() }.apply { accent = true })
    private val cancelButton = widgets.add(Button(tr("cancel", "Cancel")) { UiManager.pop() })
    private val seed = initial.seed
    private var removeAt = -1

    override val panelWidth: Float get() = fitWidth(PANEL_W, min = PANEL_MIN_W)
    override val panelHeight: Float get() = heightFor(rows.size * ROW_STEP + BUTTON_H + GAP + HINT_H * 2f)

    init {
        // Equal shares stay blank, so adding a block splits them again.
        val equal = initial.format().none { it == '%' }
        initial.entries.forEach { add(it, if (equal) "" else formatPercent(it.weight)) }
    }

    override fun renderContent(mouseX: Float, mouseY: Float) {
        if (removeAt >= 0) {
            widgets.remove(rows.removeAt(removeAt).percent)
            removeAt = -1
        }
        val weights = weights()
        var y = contentY
        rows.forEachIndexed { index, row ->
            renderRow(row, index, y, weights?.get(index), mouseX, mouseY)
            y += ROW_STEP
        }
        addButton.enabled = rows.size < MAX_ROWS
        addButton.render(contentX, y, addButton.naturalWidth() + Theme.PADDING, BUTTON_H, mouseX, mouseY)
        y += BUTTON_H + GAP
        val hint = when {
            rows.isEmpty() -> tr("mix_empty", "Add at least one block.")
            weights == null -> tr("pattern_over_100", "The percents add up to more than 100, or leave nothing for the blocks without one.")
            else -> {
                val kept = FmePattern.FULL - weights.sum()
                if (kept > LEFTOVER_MIN) {
                    tr("mix_kept", "%s%% of the blocks keep their real look.", formatPercent(kept))
                } else {
                    tr("mix_hint", "Blocks without a percent share what is left.")
                }
            }
        }
        val hintColor = if (weights == null || rows.isEmpty()) Theme.DANGER else Theme.TEXT_SECONDARY
        Render.text(hint, contentX, y, Theme.FONT_SMALL, hintColor, Fonts.regular, maxWidth = contentW)
        Render.text(info, contentX, y + HINT_H, TextStyle.SMALL_MUTED, maxWidth = contentW)
        applyButton.enabled = weights != null && rows.isNotEmpty()
        footer(mouseX, mouseY, cancelButton, applyButton)
    }

    private fun renderRow(row: Row, index: Int, y: Float, weight: Double?, mouseX: Float, mouseY: Float) {
        Render.rect(contentX, y, contentW, ROW_H, Theme.SURFACE.withAlpha(ROW_ALPHA), Theme.RADIUS_SMALL)
        val iconSize = ROW_H - ICON_INSET * 2f
        drawBlockIcon(row.entry.blockId, contentX + ICON_INSET, y + ICON_INSET, iconSize)
        val removeX = contentX + contentW - REMOVE_W - ICON_INSET
        val percentX = removeX - PERCENT_GAP - PERCENT_SIGN_W - PERCENT_W
        val nameX = contentX + ROW_H + Theme.PADDING_SMALL
        Render.text(
            blockLabel(row.entry), nameX, Render.centerY(y, ROW_H, TextStyle.SMALL_PRIMARY_MEDIUM), TextStyle.SMALL_PRIMARY_MEDIUM,
            maxWidth = percentX - nameX - Theme.PADDING_SMALL,
        )
        row.percent.placeholder = weight?.let(::formatPercent) ?: ""
        row.percent.invalid = weight == null && row.percent.text.isNotEmpty()
        row.percent.render(percentX, y + FIELD_INSET, PERCENT_W, ROW_H - FIELD_INSET * 2f, mouseX, mouseY)
        Render.text("%", percentX + PERCENT_W + 3f, Render.centerY(y, ROW_H, TextStyle.SMALL_SECONDARY), TextStyle.SMALL_SECONDARY)
        val removeY = y + (ROW_H - REMOVE_W) / 2f
        val overRemove = widgets.clickable(removeX, removeY, REMOVE_W, REMOVE_W) { removeAt = index }
        Render.icon(LucideIcons.circleX, removeX + 2f, removeY + 2f, REMOVE_W - 4f, if (overRemove) Theme.DANGER else Theme.TEXT_SECONDARY)
    }

    /** Each row's percent, blank ones sharing the rest; null when they pass 100 or a typed one isn't a percent. */
    private fun weights(): List<Double>? {
        val given = rows.map { row ->
            val text = row.percent.text.trim()
            if (text.isEmpty()) null else text.toDoubleOrNull()?.takeIf { it > 0.0 && it <= FmePattern.FULL } ?: return null
        }
        return fmeMixWeights(given)
    }

    private fun add(entry: FmePatternEntry, percent: String) {
        val input = widgets.add(TextInput(maxLength = PERCENT_MAX_CHARS, charFilter = { it.isDigit() || it == '.' })).apply {
            text = percent
            onEnter = { apply() }
        }
        rows += Row(entry, input)
    }

    private fun pickBlock() = UiManager.push(blockPicker(panelX, panelX + panelW, panelY) { blockId ->
        if (rows.none { it.entry.blockId == blockId && it.entry.properties.isEmpty() }) add(FmePatternEntry(blockId), "")
    })

    private fun apply() {
        val weights = weights() ?: return
        if (rows.isEmpty()) return
        val pattern = FmePattern(rows.mapIndexed { index, row -> row.entry.copy(weight = weights[index]) }, seed)
        if (onApply(pattern)) UiManager.pop()
    }

    companion object {
        private val tr = I18n.scope("blackaddons.fme")

        private val itemIds by lazy { Platform.world.registeredBlocks.associate { it.blockId to it.itemId } }
        private val pickerBlocks by lazy {
            listOf(GridPicker.Entry(FME_AIR, tr("air_hide", "Air (hides blocks)"))) +
                Platform.world.registeredBlocks.map { GridPicker.Entry(it.blockId, displayName(it.blockId)) }
        }

        /** The block grid shared by every FME mix, beside the card spanning [sideLeft]..[sideRight]. */
        fun blockPicker(sideLeft: Float, sideRight: Float, top: Float, onPick: (String) -> Unit) = GridPicker(
            sideLeft, sideRight, top, current = null,
            searchHint = tr("search", "Search blocks..."),
            noMatch = tr("no_blocks", "No blocks match."),
            entries = { pickerBlocks },
            drawIcon = { entry, x, y, size -> drawBlockIcon(entry.id, x, y, size) },
            onPick = onPick,
        )

        fun drawBlockIcon(blockId: String, x: Float, y: Float, size: Float) {
            val itemId = itemIds[blockId]
            if (itemId != null) Render.item(itemId, x, y, size, size, Theme.RADIUS_SMALL) else Render.icon(LucideIcons.eyeOff, x, y, size, Theme.TEXT_SECONDARY)
        }

        fun blockLabel(entry: FmePatternEntry): String {
            val name = if (entry.blockId == FME_AIR) tr("air_hide", "Air (hides blocks)") else displayName(entry.blockId)
            return if (entry.properties.isEmpty()) name else "$name [${formatFmeState(entry.properties)}]"
        }

        private fun formatPercent(value: Double): String =
            if (value == Math.rint(value)) value.toLong().toString() else "%.1f".format(Locale.ROOT, value).trimEnd('0').trimEnd('.')

        private const val PANEL_W = 360f
        private const val PANEL_MIN_W = 280f
        private const val ROW_H = 26f
        private const val ROW_STEP = 30f
        private const val ROW_ALPHA = 70
        private const val ICON_INSET = 4f
        private const val FIELD_INSET = 3f
        private const val PERCENT_W = 40f
        private const val PERCENT_SIGN_W = 12f
        private const val PERCENT_GAP = 6f
        private const val REMOVE_W = 20f
        private const val BUTTON_H = 22f
        private const val GAP = 8f
        private const val HINT_H = 16f
        private const val MAX_ROWS = 8
        private const val PERCENT_MAX_CHARS = 5
        private const val LEFTOVER_MIN = 0.05
    }
}
