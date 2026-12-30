package org.blackaddons.api.ui.screen

import org.blackaddons.api.Platform
import org.blackaddons.api.input.Keys
import org.blackaddons.api.ui.render.Render
import org.blackaddons.api.ui.theme.Fonts
import org.blackaddons.api.ui.theme.TextStyle
import org.blackaddons.api.ui.theme.Theme
import org.blackaddons.api.ui.theme.Theme.withAlpha
import org.blackaddons.api.ui.widget.Button
import org.blackaddons.api.ui.widget.MouseButtonInput
import org.blackaddons.api.ui.widget.ScrollableList
import org.blackaddons.api.util.I18n
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource

/**
 * Shows an exported share string and copies it to the clipboard on open.
 * Grows up to [MAX_LINES] lines, then scrolls; click selects all and `Ctrl+A`/`Ctrl+C` work.
 */
open class ShareModal(
    title: String,
    private val headline: String,
    private val exported: String,
    private val hint: String = I18n.trOr("blackaddons.portable.share_hint", "They import it from the same menu, or with /b import."),
    private val copyAgainLabel: () -> String = { I18n.trOr("blackaddons.portable.copy_again", "Copy again") },
    private val copiedLabel: () -> String = { I18n.trOr("blackaddons.portable.copied_mark", "Copied") },
    closeLabel: String = I18n.trOr("blackaddons.portable.close", "Close"),
) : ModalPanel(title) {

    override val panelWidth: Float get() = fitWidth(420f, margin = 24f)
    override val panelHeight: Float
        get() {
            val w = panelWidth - Theme.PADDING_LARGE * 2f
            return minOf(heightFor(headerHeight(w) + boxHeight(w)), UiManager.screenHeight - 24f).coerceAtLeast(0f)
        }

    private var copiedAt: TimeSource.Monotonic.ValueTimeMark? = null
    private var selected = false

    private var lines: List<String> = emptyList()
    private var wrappedFor = 0f

    private val lineList = widgets.add(ScrollableList<String>().apply {
        rowGap = 0f
        drawBackground = false
        drawRow = { line, _, x, y, _ -> drawLine(line, x, y) }
    })

    private val copyButton = widgets.add(Button(currentCopyLabel()) { copy() })
    private val doneButton = widgets.add(Button(closeLabel) { UiManager.pop() }.apply { accent = true })

    init {
        copy()
        keys.on(Keys.A, ctrl = true) { selected = true }
        keys.on(Keys.C, ctrl = true) {
            selected = true
            copy()
        }
    }

    override fun renderContent(mouseX: Float, mouseY: Float) {
        Render.text(headline, contentX, contentY, TextStyle.BODY_PRIMARY_MEDIUM, maxWidth = contentW)
        Render.wrappedText(
            hint, contentX, contentY + Theme.FONT_BODY + HINT_GAP, contentW,
            TextStyle.SMALL_MUTED, HINT_LINE_STEP,
        )

        val boxY = contentY + headerHeight(contentW)
        val boxH = (footerTop - FOOTER_GAP - boxY).coerceAtLeast(0f)
        Render.rect(contentX, boxY, contentW, boxH, Theme.SURFACE.withAlpha(150), Theme.RADIUS_SMALL)
        Render.hollowRect(
            contentX, boxY, contentW, boxH, 1f,
            if (selected) Theme.ACCENT.withAlpha(160) else Theme.BORDER, Theme.RADIUS_SMALL,
        )
        widgets.clickable(contentX, boxY, contentW, boxH) { selected = true }

        lineList.rowHeight = lineStep()
        lineList.items = wrapped(textWidth(contentW))
        lineList.render(contentX, boxY + BOX_PAD, contentW, boxH - BOX_PAD * 2f)

        copyButton.label = currentCopyLabel()
        footer(mouseX, mouseY, doneButton, leading = copyButton)
    }

    override fun contentClicked(mouse: MouseButtonInput): Boolean {
        selected = false
        return super.contentClicked(mouse)
    }

    private fun currentCopyLabel(): String {
        val fresh = copiedAt?.let { it.elapsedNow() < CONFIRM } == true
        return if (fresh) copiedLabel() else copyAgainLabel()
    }

    private fun drawLine(line: String, x: Float, y: Float) {
        val h = lineList.rowHeight
        if (selected) Render.rect(x, y, Render.textWidth(line, Theme.FONT_SMALL, Fonts.regular), h, Theme.ACCENT.withAlpha(70))
        Render.text(
            line, x, Render.centerY(y, h, Theme.FONT_SMALL, Fonts.regular),
            Theme.FONT_SMALL, if (selected) Theme.TEXT_PRIMARY else Theme.TEXT_SECONDARY, Fonts.regular,
        )
    }

    private fun headerHeight(w: Float): Float =
        Theme.FONT_BODY + HINT_GAP +
            Render.wrappedTextHeight(hint, w, Theme.FONT_SMALL, Fonts.regular, HINT_LINE_STEP) + Theme.PADDING

    private fun textWidth(boxW: Float) = boxW - ScrollableList.SIDE_INSET * 2f

    private fun wrapped(w: Float): List<String> {
        if (wrappedFor != w) {
            lines = Render.wrapText(exported, w, Theme.FONT_SMALL, Fonts.regular)
            wrappedFor = w
        }
        return lines
    }

    private fun lineStep() = Render.textHeight(Theme.FONT_SMALL, Fonts.regular) * LINE_STEP

    private fun boxHeight(boxW: Float): Float {
        val shown = wrapped(textWidth(boxW)).size.coerceIn(1, MAX_LINES)
        return shown * lineStep() + BOX_PAD * 2f
    }

    private fun copy() {
        Platform.clipboard.copy(exported)
        copiedAt = TimeSource.Monotonic.markNow()
    }

    companion object {
        private const val LINE_STEP = 1.35f
        private const val HINT_LINE_STEP = 1.3f
        private const val HINT_GAP = 4f
        private val CONFIRM = 1600.milliseconds
        private const val MAX_LINES = 8
        private const val BOX_PAD = 6f

        /** Pushes or overlays a [ShareModal] and copies [exported] immediately. */
        fun show(
            title: String,
            headline: String,
            exported: String,
            hint: String = I18n.trOr("blackaddons.portable.share_hint", "They import it from the same menu, or with /b import."),
            over: Boolean = false,
        ) {
            val modal = ShareModal(title, headline, exported, hint)
            if (over) UiManager.overlay(modal) else UiManager.push(modal)
        }
    }
}
