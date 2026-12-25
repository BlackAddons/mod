package org.blackaddons.api.ui.widget

import org.blackaddons.api.ui.anim.Animation
import org.blackaddons.api.ui.anim.DecayAnimation
import org.blackaddons.api.ui.anim.isVisible
import org.blackaddons.api.ui.layout.Rect
import org.blackaddons.api.ui.render.Render
import org.blackaddons.api.ui.theme.TextStyle
import org.blackaddons.api.ui.theme.Theme
import org.blackaddons.api.ui.widget.text.TextInput
import org.blackaddons.api.util.color.lerpColor
import org.blackaddons.api.util.lerp
import org.blackaddons.api.util.near
import org.blackaddons.api.util.snapToStep
import kotlin.math.abs
import kotlin.math.round

/** Self-contained ClickGUI slider: owns its [value] and drag. [step] snaps (0 = free); the thumb eases. */
class Slider(
    var min: Double = 0.0,
    var max: Double = 1.0,
    value: Double = 0.0,
    var step: Double = 0.0,
    var onChange: (Double) -> Unit = {},
) : Widget {

    private val bounds = Rect()
    private val fill = DecayAnimation()
    private var dragging = false

    private val valueBounds = Rect()
    private val valueHover = Animation(durationMs = Theme.ANIM_HOVER.toLong())
    private var valueScale = 1.0
    private var shownNumber = ""

    private var typing = false
    private val opening = Animation()
    private val input by lazy {
        TextInput(charFilter = { it.isDigit() || it in "-.," }).apply {
            boxed = false
            blurOnClickOutside = false
            onEnter = { applyTyped() }
            onEscape = { stopTyping() }
        }
    }

    var enabled: Boolean = true

    /** Marked on the track - pass the setting's default. */
    var defaultValue: Double? = null

    /** Clamped and snapped; setting it fires [onChange]. */
    var value: Double = value.coerceIn(min, max)
        set(v) {
            val snapped = v.snapToStep(min, max, step)
            val changed = snapped != field
            field = snapped
            if (changed) onChange(snapped)
        }

    /** Without firing [onChange]. */
    fun sync(v: Double) {
        val saved = onChange
        onChange = {}
        try {
            value = v
        } finally {
            onChange = saved
        }
    }

    /** Height is fixed at 2x [trackHeight]. */
    var boxWidth: Float = 140f
    var trackHeight: Float = 6f

    override val width: Float get() = boxWidth
    override val height: Float get() = trackHeight * 2f

    override fun draw(x: Float, y: Float) = render(x, y, width, height, UiMouse.x, UiMouse.y)

    /** [Render.slider] centers the thumb on the track end, shadow included. */
    private val thumbInset: Float get() = trackHeight + THUMB_SHADOW

    fun render(x: Float, y: Float, w: Float, h: Float, mouseX: Float, mouseY: Float) {
        bounds.set(x, y, w, h)
        val cy = y + (h - trackHeight) / 2f
        // Keeps the thumb inside the claimed width at either end.
        val trackX = x + thumbInset
        val trackW = (w - thumbInset * 2f).coerceAtLeast(1f)
        val target = if (dragging) ((mouseX - trackX) / trackW).coerceIn(0f, 1f) else fraction()
        val t = fill.get(target)
        Render.slider(trackX, cy, trackW, trackHeight, t, active = enabled)
        drawDefaultMark(trackX, cy, trackW)
    }

    /** Draws [number], which shows [value] times [scale], and returns its width. Clicking it types a new one there. */
    fun renderValue(number: String, x: Float, y: Float, style: TextStyle, scale: Double = 1.0, growLeft: Boolean = false): Float {
        shownNumber = number
        valueScale = scale
        opening.animateTo(if (typing) 1f else 0f)
        val open = opening.get()

        val restW = Render.textWidth(number, style)
        val h = Render.textHeight(style.size, style.font)
        val w = if (open.isVisible) lerp(restW, maxOf(restW, Render.textWidth(widestNumber(scale), style)), open) else restW
        val left = if (growLeft) x + restW - w else x
        valueBounds.set(left - Theme.PADDING_SMALL, y - Theme.PADDING_SMALL / 2f, w + Theme.PADDING_SMALL * 2f, h + Theme.PADDING_SMALL)

        val pad = Theme.PADDING_SMALL * open
        if (open.isVisible) TextInput.drawBox(left - pad, y - pad / 2f, w + pad * 2f, h + pad, Theme.ACCENT, open)

        val hovered = enabled && valueBounds.has(UiMouse.x, UiMouse.y)
        valueHover.animateTo(if (hovered || typing) 1f else 0f)
        if (typing) {
            input.fontSize = style.size
            input.font = style.font
            input.alignRight = growLeft
            input.render(valueBounds.x, valueBounds.y, valueBounds.w, valueBounds.h, UiMouse.x, UiMouse.y)
        } else {
            Render.text(number, x, y, style.size, lerpColor(style.color, Theme.TEXT_PRIMARY, valueHover.get()), style.font)
        }
        return w + pad
    }

    /** Widest displayable value; exact in the monospace font. */
    internal fun widestNumber(scale: Double = 1.0): String = buildString {
        if (min < 0.0) append('-')
        repeat((maxOf(abs(min), abs(max)) * scale).toLong().toString().length) { append('0') }
        val places = decimals(step * scale)
        if (places > 0) {
            append('.')
            repeat(places) { append('0') }
        }
    }

    private fun decimals(step: Double): Int {
        if (step >= 1.0) return 0
        var places = 0
        var scaled = step
        while (places < MAX_DECIMALS && !scaled.near(round(scaled))) {
            scaled *= 10.0
            places++
        }
        return places
    }

    private fun startTyping() {
        typing = true
        input.text = shownNumber
        input.editor.selectAll()
        input.focused = true
    }

    private fun typedValue(): Double? =
        if (!typing || input.text == shownNumber) null
        else input.text.replace(',', '.').toDoubleOrNull()?.let { (it / valueScale).snapToStep(min, max, step) }

    private fun applyTyped() {
        val typed = typedValue()
        stopTyping()
        if (typed != null) value = typed
    }

    private fun stopTyping() {
        typing = false
        input.focused = false
    }

    override var focused: Boolean
        get() = typing
        set(value) {
            if (!value && typing) applyTyped()
        }

    override fun keyPressed(key: KeyInput): Boolean = typing && input.keyPressed(key)

    override fun charTyped(typed: CharInput): Boolean = typing && input.charTyped(typed)

    /**
     * Always drawn - hiding it near the thumb made the default hardest to hit exactly when it mattered. Works
     * with the magnet in [setFromMouse].
     */
    private fun drawDefaultMark(x: Float, cy: Float, w: Float) {
        val def = defaultValue ?: return
        if (max <= min || def < min || def > max) return
        val markX = x + w * ((def - min) / (max - min)).toFloat()
        Render.circle(markX, cy + trackHeight / 2f, MARK_RADIUS, Theme.TEXT_MUTED)
    }

    private fun fraction(): Float =
        if (max <= min) 0f else (((typedValue() ?: value) - min) / (max - min)).toFloat().coerceIn(0f, 1f)


    // Maps over the track, not the hit area, so dragging to an edge lands exactly on min/max.
    private fun setFromMouse(mouseX: Float) {
        val trackW = bounds.w - thumbInset * 2f
        if (trackW <= 0f) return
        val t = ((mouseX - bounds.x - thumbInset) / trackW).coerceIn(0f, 1f)
        value = magnet(min + (max - min) * t, trackW)
    }

    /** Snaps to the default within [MAGNET_PX]. In pixels, not value, so it feels the same at every range. */
    private fun magnet(raw: Double, trackW: Float): Double {
        val def = defaultValue ?: return raw
        if (max <= min || def < min || def > max) return raw
        val perPixel = (max - min) / trackW
        return if (abs(raw - def) <= MAGNET_PX * perPixel) def else raw
    }

    override fun mouseClicked(mouse: MouseButtonInput): Boolean {
        if (typing) {
            if (input.mouseClicked(mouse)) return true
            applyTyped()
        }
        if (mouse.isLeft && enabled && valueBounds.has(mouse.x, mouse.y)) {
            startTyping()
            return true
        }
        if (!mouse.isLeft || !enabled || !bounds.has(mouse.x, mouse.y)) return false
        dragging = true
        setFromMouse(mouse.x)
        return true
    }

    override fun mouseReleased(mouse: MouseButtonInput): Boolean {
        if (typing) input.mouseReleased(mouse)
        if (mouse.isLeft && dragging) {
            dragging = false
            return true
        }
        return false
    }

    override fun mouseDragged(drag: MouseDragInput): Boolean {
        if (typing) return input.mouseDragged(drag)
        if (!dragging) return false
        setFromMouse(drag.x)
        return true
    }

    /** Ctrl+wheel only; a plain wheel scrolls the list the slider sits in. */
    override fun mouseScrolled(wheel: MouseScrollInput): Boolean {
        if (!enabled || typing || !UiKeys.ctrl || !bounds.has(wheel.x, wheel.y)) return false
        value += (if (step > 0.0) step else (max - min) / 20.0) * wheel.amount
        return true
    }

    fun clearBounds() {
        bounds.clear()
        valueBounds.clear()
    }

    private companion object {
        /** Matches the 1px shadow of [Render.slider]. */
        const val THUMB_SHADOW = 1f

        const val MARK_RADIUS = 1.75f

        const val MAGNET_PX = 4f

        const val MAX_DECIMALS = 2
    }
}
