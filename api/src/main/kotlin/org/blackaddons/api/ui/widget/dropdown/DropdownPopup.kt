package org.blackaddons.api.ui.widget.dropdown

import org.blackaddons.api.input.Keys
import org.blackaddons.api.ui.anim.Animation
import org.blackaddons.api.ui.anim.isVisible
import org.blackaddons.api.ui.layout.Rect
import org.blackaddons.api.ui.layout.hit
import org.blackaddons.api.ui.render.Render
import org.blackaddons.api.ui.theme.Theme
import org.blackaddons.api.ui.theme.Theme.withAlpha
import org.blackaddons.api.ui.widget.*
import java.awt.Color
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource

// Shared box and list for Dropdown and MultiSelectDropdown; the owner draws rows and handles clicks.
internal class DropdownPopup(private val control: PopupControl) {

    // Clickable box, and whether it was drawn this frame.
    val box = Rect()

    var dropUp = false
    var maxVisibleItems = 5

    // Keyboard / type-ahead highlighted row (-1 = none).
    var highlightedIndex = -1
        private set

    // Keeps drawing after `open` clears so it collapses smoothly.
    private val reveal = Animation()
    private val scroll = Scroll()

    // Rolling type-ahead buffer (Windows Explorer style: typing "k" jumps to Kuudra, "kk" cycles matches).
    private var searchQuery = ""
    private var searchAt: TimeSource.Monotonic.ValueTimeMark? = null

    fun drawBox(x: Float, y: Float, width: Float, height: Float, mouseX: Float, mouseY: Float) {
        box.set(x, y, width, height)
        if (!control.open && highlightedIndex != -1) clearSearch()
        reveal.animateTo(if (control.open) 1f else 0f)
        val bg = when {
            control.open -> Theme.SURFACE_ACTIVE
            hit(mouseX, mouseY, x, y, width, height) -> Theme.SURFACE_HOVER
            else -> Theme.SURFACE
        }
        Render.rect(x, y, width, height, bg, Theme.RADIUS_SMALL)
        Chevron.draw(x + width - 9f, y + height / 2f, 5f, 1.6f, 1f - 2f * reveal.get())
    }

    // drawRow gets (index, x, y, width, hovered).
    fun drawList(rowCount: Int, mouseX: Float, mouseY: Float, drawRow: (Int, Float, Float, Float, Boolean) -> Unit) {
        if (rowCount == 0) return
        val shown = reveal.get()
        if (!shown.isVisible) return

        val rowH = box.h
        val listH = listHeight(rowCount)
        val top = listTop(rowCount)
        val viewX = box.x + LIST_PAD
        val viewY = top + LIST_PAD
        val viewW = box.w - LIST_PAD * 2f
        val viewH = listH - LIST_PAD * 2f
        val offset = scroll.update(viewX, viewY, viewW, viewH, rowCount * rowH)

        val visH = listH * shown
        Render.pushScissor(box.x, if (dropUp) box.y - visH else top, box.w, visH)
        Render.rect(box.x, top, box.w, listH, POPUP_BG, Theme.RADIUS_SMALL)

        val rowW = if (rowCount > maxVisibleItems) viewW - SCROLL_GUTTER else viewW
        Render.pushScissor(viewX, viewY, viewW, viewH)
        for (i in 0 until rowCount) {
            val rowY = viewY + i * rowH - offset
            if (rowY + rowH < viewY || rowY > viewY + viewH) continue
            val hovered = control.open && hit(mouseX, mouseY, viewX, rowY, rowW, rowH)
            val focused = control.open && i == highlightedIndex
            when {
                focused -> {
                    Render.rect(viewX, rowY, rowW, rowH, Theme.ACCENT.withAlpha(56), Theme.RADIUS_SMALL)
                    Render.hollowRect(viewX, rowY, rowW, rowH, 1f, Theme.ACCENT.withAlpha(170), Theme.RADIUS_SMALL)
                }
                hovered -> Render.rect(viewX, rowY, rowW, rowH, Theme.SURFACE_HOVER, Theme.RADIUS_SMALL)
            }
            drawRow(i, viewX, rowY, rowW, hovered || focused)
        }
        Render.popScissor()
        Render.hollowRect(box.x, top, box.w, listH, BORDER_W, Theme.BORDER.withAlpha(220), Theme.RADIUS_SMALL)
        scroll.draw()
        Render.popScissor()
    }

    fun charTyped(typed: CharInput, labels: List<String>): Boolean {
        if (!control.open || labels.isEmpty() || typed.char.isISOControl()) return false
        val ch = typed.char.lowercaseChar()
        if (ch == ' ' && searchQuery.isEmpty()) return false

        val fresh = searchAt?.let { it.elapsedNow() <= SEARCH_TIMEOUT } == true
        val repeatedSame = fresh && searchQuery.length == 1 && searchQuery[0] == ch
        searchAt = TimeSource.Monotonic.markNow()

        val found = if (repeatedSame) {
            findMatching(labels, ch.toString(), startAfter = highlightedIndex)
        } else {
            searchQuery = if (fresh) searchQuery + ch else ch.toString()
            findMatching(labels, searchQuery, startAfter = -1)
                ?: if (searchQuery.length > 1) {
                    // Fall back to fresh single-letter jump if multi-char prefix has no match.
                    searchQuery = ch.toString()
                    findMatching(labels, searchQuery, startAfter = -1)
                } else {
                    null
                }
        }
        if (found != null) {
            highlightedIndex = found
            ensureVisible(found, labels.size)
        }
        return true
    }

    fun keyPressed(key: KeyInput, rowCount: Int, onActivate: (Int) -> Unit): Boolean {
        if (!control.open) return false
        when (key.code) {
            Keys.DOWN -> {
                if (rowCount > 0) {
                    highlightedIndex = if (highlightedIndex < 0) 0 else (highlightedIndex + 1) % rowCount
                    ensureVisible(highlightedIndex, rowCount)
                }
                return true
            }
            Keys.UP -> {
                if (rowCount > 0) {
                    highlightedIndex = if (highlightedIndex <= 0) rowCount - 1 else highlightedIndex - 1
                    ensureVisible(highlightedIndex, rowCount)
                }
                return true
            }
            Keys.ENTER, Keys.KP_ENTER -> {
                if (highlightedIndex in 0 until rowCount) onActivate(highlightedIndex)
                return true
            }
            Keys.BACKSPACE -> {
                if (searchQuery.isNotEmpty()) searchQuery = searchQuery.dropLast(1)
                return true
            }
            Keys.ESCAPE -> {
                control.open = false
                clearSearch()
                return true
            }
            else -> return false
        }
    }

    private fun findMatching(labels: List<String>, needle: String, startAfter: Int): Int? {
        val n = labels.size
        if (n == 0 || needle.isEmpty()) return null
        val start = if (startAfter in 0 until n) (startAfter + 1) % n else 0
        // Prefix match first (classic Explorer feel), then substring fallback (e.g. "end" -> "The End").
        for (step in 0 until n) {
            val idx = (start + step) % n
            if (labels[idx].startsWith(needle, ignoreCase = true)) return idx
        }
        for (step in 0 until n) {
            val idx = (start + step) % n
            if (labels[idx].contains(needle, ignoreCase = true)) return idx
        }
        return null
    }

    private fun ensureVisible(index: Int, rowCount: Int) {
        if (rowCount <= maxVisibleItems || box.h <= 0f) return
        val rowH = box.h
        val viewH = minOf(rowCount, maxVisibleItems) * rowH
        val rowTop = index * rowH
        val rowBottom = rowTop + rowH
        when {
            rowTop < scroll.targetOffset -> scroll.scrollTo(rowTop)
            rowBottom > scroll.targetOffset + viewH -> scroll.scrollTo(rowBottom - viewH)
        }
    }

    fun clearSearch() {
        highlightedIndex = -1
        searchQuery = ""
        searchAt = null
    }

    fun onList(mouseX: Float, mouseY: Float, rowCount: Int): Boolean =
        hit(mouseX, mouseY, box.x, listTop(rowCount), box.w, listHeight(rowCount))

    fun rowAt(mouseX: Float, mouseY: Float, rowCount: Int): Int? {
        if (!onList(mouseX, mouseY, rowCount)) return null
        return ((mouseY - listTop(rowCount) - LIST_PAD + scroll.offset) / box.h).toInt().takeIf { it in 0 until rowCount }
    }

    // The bar takes a press before the rows.
    fun scrollClicked(mouse: MouseButtonInput): Boolean = control.open && scroll.mouseClicked(mouse)

    fun mouseDragged(drag: MouseDragInput): Boolean =
        scroll.mouseDragged(drag)

    fun mouseReleased(mouse: MouseButtonInput): Boolean = scroll.mouseReleased(mouse)

    // Closed, it must not swallow the wheel where it last hung.
    fun mouseScrolled(wheel: MouseScrollInput): Boolean =
        control.open && scroll.mouseScrolled(wheel)

    fun reset() {
        reveal.set(0f)
        scroll.reset()
        clearSearch()
    }

    private fun listHeight(rowCount: Int) = minOf(rowCount, maxVisibleItems) * box.h + LIST_PAD * 2f

    private fun listTop(rowCount: Int) = if (dropUp) box.y - listHeight(rowCount) else box.y + box.h

    private companion object {
        val POPUP_BG = Color(16, 18, 24, 255)
        const val SCROLL_GUTTER = Scroll.LANE_WIDTH + 2f
        const val BORDER_W = 1.5f
        const val LIST_PAD = BORDER_W + 2f
        val SEARCH_TIMEOUT = 900.milliseconds
    }
}
