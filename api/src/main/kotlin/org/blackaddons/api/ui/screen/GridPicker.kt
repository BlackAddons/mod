package org.blackaddons.api.ui.screen

import org.blackaddons.api.ui.render.Render
import org.blackaddons.api.ui.theme.TextStyle
import org.blackaddons.api.ui.theme.Theme
import org.blackaddons.api.ui.theme.Theme.withAlpha
import org.blackaddons.api.ui.widget.Scroll
import org.blackaddons.api.ui.widget.text.TextInput
import java.awt.Color
import kotlin.math.min

/**
 * A searchable icon grid beside a card spanning [sideLeft]..[sideRight], so the two never overlap. Picking closes it.
 * [entries] is null while loading, and [status] then says why; [drawIcon] paints one 16 px icon.
 */
class GridPicker(
    private val sideLeft: Float,
    private val sideRight: Float,
    private val top: Float,
    private val current: String?,
    searchHint: String,
    private val noMatch: String,
    private val status: () -> String = { "" },
    private val entries: () -> List<Entry>?,
    private val drawIcon: (Entry, x: Float, y: Float, size: Float) -> Unit,
    private val onPick: (String) -> Unit,
) : Popover() {

    /** [accent] tints the cell, e.g. a rarity. */
    class Entry(val id: String, val name: String, val accent: Color? = null) {
        internal val nameKey = name.lowercase()
        internal val idKey = id.lowercase()
    }

    private val scroll = widgets.add(Scroll())

    private var query = ""
    private var results: List<Entry> = emptyList()
    private var resultsFor: String? = null
    private var resultsOf: List<Entry>? = null

    private val search = widgets.add(TextInput(placeholder = searchHint)).apply {
        onTextChanged = {
            query = it
            scroll.scrollTo(0f)
        }
        onEnter = { results.firstOrNull()?.let(::pick) }
    }

    override fun onShow() {
        widgets.focus(search)
    }

    override fun render(mouseX: Float, mouseY: Float, deltaTicks: Float) {
        val all = entries()
        val shown = all?.let(::filtered).orEmpty()
        place(Theme.PADDING * 2f + FIELD_H + GAP + GRID_H)

        drawCard(rise = RISE) {
            val x = card.x + Theme.PADDING
            var y = card.y + Theme.PADDING
            search.render(x, y, INNER_W, FIELD_H, mouseX, mouseY)
            y += FIELD_H + GAP
            when {
                all == null -> message(status(), x, y)
                shown.isEmpty() -> message(noMatch, x, y)
                else -> grid(shown, x, y)
            }
        }
    }

    private fun place(h: Float) {
        val right = sideRight + ANCHOR_GAP
        val x = if (right + WIDTH + MARGIN <= UiManager.screenWidth) right else (sideLeft - ANCHOR_GAP - WIDTH).coerceAtLeast(MARGIN)
        val y = top.coerceIn(MARGIN, maxOf(MARGIN, UiManager.screenHeight - h - MARGIN))
        card.set(x, y, WIDTH, h)
    }

    private fun grid(shown: List<Entry>, x: Float, y: Float) {
        val rows = (shown.size + COLS - 1) / COLS
        scroll.render(x, y, INNER_W, GRID_H, rows * CELL) { offset ->
            val first = (offset / CELL).toInt().coerceAtLeast(0)
            val last = min(rows - 1, ((offset + GRID_H) / CELL).toInt())
            for (row in first..last) {
                for (col in 0 until COLS) {
                    val entry = shown.getOrNull(row * COLS + col) ?: break
                    cell(entry, x + col * CELL, y + row * CELL - offset)
                }
            }
        }
    }

    private fun cell(entry: Entry, cx: Float, cy: Float) {
        val bx = cx + CELL_INSET
        val by = cy + CELL_INSET
        val size = CELL - CELL_INSET * 2f
        val hovered = widgets.clickable(bx, by, size, size) { pick(entry) }
        Render.rect(bx, by, size, size, if (hovered) Theme.SURFACE_HOVER else Theme.SURFACE, Theme.RADIUS_SMALL)
        entry.accent?.let { Render.rect(bx, by, size, size, it.withAlpha(if (hovered) HOVER_TINT else TINT), Theme.RADIUS_SMALL) }
        val border = when {
            entry.id == current?.trim() -> Theme.ACCENT
            hovered -> entry.accent ?: Theme.TEXT_MUTED
            else -> null
        }
        border?.let { Render.hollowRect(bx, by, size, size, 1f, it, Theme.RADIUS_SMALL) }
        val inset = (size - ICON) / 2f
        drawIcon(entry, bx + inset, by + inset, ICON)
        if (hovered) Tooltip.show("${entry.name}\n§8${entry.id}")
    }

    private fun message(text: String, x: Float, y: Float) {
        val style = TextStyle.SMALL_MUTED
        val w = Render.textWidth(text, style.size, style.font)
        Render.text(text, x + (INNER_W - w) / 2f, y + (GRID_H - Render.textHeight(style.size, style.font)) / 2f, style)
    }

    private fun filtered(all: List<Entry>): List<Entry> {
        if (resultsFor != query || resultsOf !== all) {
            results = match(all, query)
            resultsFor = query
            resultsOf = all
        }
        return results
    }

    private fun pick(entry: Entry) {
        onPick(entry.id)
        UiManager.pop()
    }

    companion object {
        /** Exact name or id first, then prefixes, then entries holding every word. */
        fun match(entries: List<Entry>, query: String): List<Entry> {
            val q = query.trim().lowercase()
            if (q.isEmpty()) return entries
            val words = q.split(' ').filter(String::isNotEmpty)
            return entries.mapNotNull { entry ->
                val rank = when {
                    entry.nameKey == q || entry.idKey == q -> 0
                    entry.nameKey.startsWith(q) || entry.idKey.startsWith(q) -> 1
                    words.all { entry.nameKey.contains(it) || entry.idKey.contains(it) } -> 2
                    else -> return@mapNotNull null
                }
                rank to entry
            }.sortedBy { it.first }.map { it.second }
        }

        private const val COLS = 9
        private const val ROWS = 6
        private const val CELL = 22f
        private const val CELL_INSET = 1f
        private const val ICON = 16f
        private const val SCROLL_ROOM = 6f
        private const val INNER_W = COLS * CELL + SCROLL_ROOM
        private const val WIDTH = INNER_W + Theme.PADDING * 2f
        private const val GRID_H = ROWS * CELL
        private const val FIELD_H = 20f
        private const val GAP = 6f
        private const val ANCHOR_GAP = 4f
        private const val RISE = 4f
        private const val TINT = 0.25f
        private const val HOVER_TINT = 0.4f
    }
}
