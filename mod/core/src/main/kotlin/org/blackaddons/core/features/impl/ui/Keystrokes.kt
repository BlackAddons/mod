package org.blackaddons.core.features.impl.ui

import org.blackaddons.api.Platform
import org.blackaddons.api.event.WorldChangeEvent
import org.blackaddons.api.event.input.MouseClickEvent
import org.blackaddons.api.event.input.SyntheticClickEvent
import org.blackaddons.api.feature.Feature
import org.blackaddons.api.feature.settings.impl.ChromaMode
import org.blackaddons.api.hud.AnchorX
import org.blackaddons.api.hud.AnchorY
import org.blackaddons.api.hud.HudFontContext
import org.blackaddons.api.input.Keys
import org.blackaddons.api.player.MouseButton
import org.blackaddons.api.player.MoveKey
import org.blackaddons.api.ui.anim.Animation
import org.blackaddons.api.ui.anim.isVisible
import org.blackaddons.api.ui.layout.Cell
import org.blackaddons.api.ui.layout.centered
import org.blackaddons.api.ui.render.Font
import org.blackaddons.api.ui.render.Render
import org.blackaddons.api.ui.theme.Glass
import org.blackaddons.api.ui.theme.Palette
import org.blackaddons.api.ui.theme.Theme
import org.blackaddons.api.ui.theme.Theme.withAlpha
import org.blackaddons.api.ui.theme.ThemeSlot
import org.blackaddons.api.ui.theme.ThemeSpec
import org.blackaddons.api.util.FrameClock
import org.blackaddons.api.util.color.lerpColor
import org.blackaddons.api.util.expSmoothing
import org.blackaddons.api.util.lerp
import org.blackaddons.core.theme.PaletteMode
import java.awt.Color
import java.util.EnumMap
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.roundToInt

internal object Keystrokes : Feature("Glass keystrokes overlay with CPS and mouse radar.") {

    private const val GAP = 3f
    private const val KEY_SIZE = 22f
    private const val SPACE_HEIGHT = 14f
    private const val MOD_HEIGHT = 15f
    private const val MOUSE_HEIGHT = 16f
    private const val GRID_W = KEY_SIZE * 3f + GAP * 2f
    private const val HALF_W = (GRID_W - GAP) / 2f
    private const val STRIP_SIDE_W = 23f
    private const val STRIP_CENTER_W = GRID_W - STRIP_SIDE_W * 2f
    private const val KEY_TEXT_SIZE = 9f
    private const val MOD_TEXT_SIZE = 8f
    private const val SPACE_BAR_IDLE_W = 16f
    private const val SPACE_BAR_ACTIVE_W = 24f
    private const val SPACE_BAR_H = 2f
    private const val PILL_HEIGHT = 1.5f
    private const val DOT_RADIUS = 1.5f
    private const val CENTER_DOT_RADIUS = 1.1f

    private const val KEY_ALPHA = 175
    private const val PRESSED_WASH_ALPHA = 84
    private const val PRESS_ANIM_MS = 110L
    private const val SYNTHETIC_PULSE_MS = 75L
    private const val CPS_WINDOW_MS = 1000L

    private const val MOUSE_SENSITIVITY = 0.02
    private const val MOUSE_DECAY_RATE = 4.5
    private const val MOUSE_FOLLOW_RATE = 14.0
    private const val TRAIL_FADE_MS = 300f
    private const val TRAIL_CAPACITY = 100
    private const val MAX_DRAWN_TRAIL_POINTS = 48
    private const val TRAIL_SAMPLE_SPACING = 0.5
    private const val MAX_SAMPLES_PER_UPDATE = 24

    private enum class KeyId { W, A, S, D, SPACE, SHIFT, SPRINT, LMB, RMB }

    private data class GlassColors(
        val keyBg: Color,
        val border: Color,
        val accent: Color,
        val textIdle: Color,
        val textActive: Color,
        val perCharChroma: Boolean,
    )

    private val defaultPalette: Palette = ThemeSpec.MIDNIGHT.resolve()

    private val showShiftSprint by boolean("Shift & Sprint Row", true)
        .withDescription("Show SHIFT and CTRL keys below Space.")
    private val showMouseRow by boolean("Mouse & CPS Row", true)
        .withDescription("Show LMB/RMB CPS counters and the mouse radar.")
    private val pressAnimation by boolean("Press Animation", true)
        .withDescription("Smoothly transition glass highlights on press and release.")
    private val textShadow by boolean("Text Shadow", false)
        .withDescription("Draw a drop shadow behind key labels and the mouse dot.")

    private val palette by mode("Palette", default = PaletteMode.THEME.label, modes = PaletteMode.labels)
        .withDescription(
            "Default = the BlackAddons colors.\n" +
                "Theme = follows your UI theme's accent and background.\n" +
                "Custom = your own colors below.",
        )
        .group(PaletteMode.GROUP)

    private val customBackground by color(
        "Background",
        defaultPalette[ThemeSlot.BACKGROUND].withAlpha(KEY_ALPHA),
        allowAlpha = true,
    ).withDescription("Translucent glass fill of each key.")
        .group(PaletteMode.GROUP)
        .showIf(::isCustom)

    private val customBorder by color(
        "Border",
        defaultPalette[ThemeSlot.BORDER],
        allowAlpha = true,
    ).withDescription("Idle 1px outline around each glass key.")
        .group(PaletteMode.GROUP)
        .showIf(::isCustom)

    private val customAccent by color(
        "Accent",
        defaultPalette[ThemeSlot.ACCENT],
        allowAlpha = true,
    ).withDescription("Glass wash, active border, indicator pill and mouse dot color.")
        .group(PaletteMode.GROUP)
        .showIf(::isCustom)

    private val customText by color(
        "Text",
        defaultPalette[ThemeSlot.TEXT_PRIMARY],
        allowAlpha = true,
        textChroma = true,
    ).withDescription("Key label color.")
        .group(PaletteMode.GROUP)
        .showIf(::isCustom)

    private fun isCustom() = PaletteMode.of(palette.value) == PaletteMode.CUSTOM

    private val frameClock = FrameClock()
    private val keyAnims = EnumMap<KeyId, Animation>(KeyId::class.java).apply {
        KeyId.entries.forEach { put(it, Animation(durationMs = PRESS_ANIM_MS)) }
    }
    private val lmbClicks = ArrayDeque<Long>()
    private val rmbClicks = ArrayDeque<Long>()
    private var lmbSyntheticUntil = 0L
    private var rmbSyntheticUntil = 0L

    private val radar = MouseRadar()

    @Suppress("unused")
    private val hud = hudElement(
        name = "Keystrokes",
        shouldDraw = { Platform.player.isInGame },
        defaultAnchorX = AnchorX.RIGHT,
        defaultAnchorY = AnchorY.TOP,
        defaultOffsetX = -6f,
        defaultOffsetY = 6f,
    ) { example ->
        Cell(GRID_W, gridHeight()) { x, y -> draw(x, y, example) }
    }

    override fun init() {
        register<MouseClickEvent> {
            if (!event.isPress || Platform.screenHost.anyScreenOpen || !Platform.player.isInGame) return@register
            val now = System.currentTimeMillis()
            when (event.button) {
                Keys.MOUSE_LEFT -> lmbClicks.addLast(now)
                Keys.MOUSE_RIGHT -> rmbClicks.addLast(now)
            }
        }
        register<SyntheticClickEvent> {
            if (!Platform.player.isInGame) return@register
            val now = System.currentTimeMillis()
            when (event.button) {
                MouseButton.ATTACK -> {
                    lmbClicks.addLast(now)
                    lmbSyntheticUntil = now + SYNTHETIC_PULSE_MS
                }
                MouseButton.USE -> {
                    rmbClicks.addLast(now)
                    rmbSyntheticUntil = now + SYNTHETIC_PULSE_MS
                }
            }
        }
        register<WorldChangeEvent> { resetRuntimeState() }
    }

    override fun onDisable() {
        resetRuntimeState()
    }

    private fun resetRuntimeState() {
        frameClock.reset()
        keyAnims.values.forEach { it.set(0f) }
        lmbClicks.clear()
        rmbClicks.clear()
        lmbSyntheticUntil = 0L
        rmbSyntheticUntil = 0L
        radar.reset()
    }

    private fun gridHeight(): Float {
        var h = KEY_SIZE * 2f + GAP * 2f + SPACE_HEIGHT
        if (showShiftSprint.value) h += GAP + MOD_HEIGHT
        if (showMouseRow.value) h += GAP + MOUSE_HEIGHT
        return h
    }

    private fun resolveColors(): GlassColors = when (PaletteMode.of(palette.value)) {
        PaletteMode.CUSTOM -> {
            val activeText = customText.value
            GlassColors(
                keyBg = customBackground.value,
                border = customBorder.value,
                accent = customAccent.value,
                textIdle = activeText.withAlpha((activeText.alpha * 0.72f).roundToInt()),
                textActive = activeText,
                perCharChroma = customText.chroma && customText.chromaMode == ChromaMode.PER_CHAR,
            )
        }
        PaletteMode.DEFAULT -> colorsFrom(defaultPalette)
        PaletteMode.THEME -> colorsFrom(Theme.palette)
    }

    private fun colorsFrom(p: Palette) = GlassColors(
        keyBg = p[ThemeSlot.BACKGROUND].withAlpha(KEY_ALPHA),
        border = p[ThemeSlot.BORDER],
        accent = p[ThemeSlot.ACCENT],
        textIdle = p[ThemeSlot.TEXT_SECONDARY],
        textActive = p[ThemeSlot.TEXT_PRIMARY],
        perCharChroma = false,
    )

    private fun draw(originX: Float, originY: Float, example: Boolean) {
        val colors = resolveColors()
        val now = System.currentTimeMillis()
        val dt = if (example) 0.0 else frameClock.tick()

        val screenOpen = Platform.screenHost.anyScreenOpen
        val containerOpen = screenOpen && (Platform.container.title() != null || Platform.container.isPlayerInventoryOpen())
        val showInputs = !screenOpen || containerOpen
        val showClicks = !screenOpen

        val col0 = originX
        val col1 = originX + KEY_SIZE + GAP
        val col2 = originX + (KEY_SIZE + GAP) * 2f

        val rowW = originY
        val rowAsd = rowW + KEY_SIZE + GAP
        val rowSpace = rowAsd + KEY_SIZE + GAP
        val rowMods = rowSpace + SPACE_HEIGHT + GAP
        val rowMouse = if (showShiftSprint.value) rowMods + MOD_HEIGHT + GAP else rowMods

        drawTextKey(col1, rowW, KEY_SIZE, KEY_SIZE, "W", KEY_TEXT_SIZE, KeyId.W, isMovePressed(MoveKey.FORWARD, showInputs, example, true), example, colors)
        drawTextKey(col0, rowAsd, KEY_SIZE, KEY_SIZE, "A", KEY_TEXT_SIZE, KeyId.A, isMovePressed(MoveKey.LEFT, showInputs, example, false), example, colors)
        drawTextKey(col1, rowAsd, KEY_SIZE, KEY_SIZE, "S", KEY_TEXT_SIZE, KeyId.S, isMovePressed(MoveKey.BACKWARD, showInputs, example, false), example, colors)
        drawTextKey(col2, rowAsd, KEY_SIZE, KEY_SIZE, "D", KEY_TEXT_SIZE, KeyId.D, isMovePressed(MoveKey.RIGHT, showInputs, example, false), example, colors)

        drawSpaceKey(originX, rowSpace, GRID_W, SPACE_HEIGHT, isMovePressed(MoveKey.JUMP, showInputs, example, true), example, colors)

        if (showShiftSprint.value) {
            drawTextKey(originX, rowMods, HALF_W, MOD_HEIGHT, "SHIFT", MOD_TEXT_SIZE, KeyId.SHIFT, isMovePressed(MoveKey.SNEAK, showInputs, example, false), example, colors)
            drawTextKey(originX + HALF_W + GAP, rowMods, HALF_W, MOD_HEIGHT, "CTRL", MOD_TEXT_SIZE, KeyId.SPRINT, isMovePressed(MoveKey.SPRINT, showInputs, example, false), example, colors)
        }

        if (showMouseRow.value) {
            if (!example) radar.step(dt, now, showClicks)
            val lmbDown = !example && (
                (showClicks && Keys.isMouseDown(Keys.MOUSE_LEFT)) ||
                    Platform.interaction.isHeld(MouseButton.ATTACK) ||
                    now < lmbSyntheticUntil
                )
            val rmbDown = !example && (
                (showClicks && Keys.isMouseDown(Keys.MOUSE_RIGHT)) ||
                    Platform.interaction.isHeld(MouseButton.USE) ||
                    now < rmbSyntheticUntil
                )
            val lmbCps = if (example) 12 else countCps(lmbClicks, now)
            val rmbCps = if (example) 8 else countCps(rmbClicks, now)
            drawMouseBar(originX, rowMouse, lmbDown, rmbDown, lmbCps, rmbCps, now, example, colors)
        }
    }

    private fun isMovePressed(key: MoveKey, showInputs: Boolean, example: Boolean, examplePressed: Boolean): Boolean {
        if (example) return examplePressed
        if (key in Platform.movement.activeKeys) return true
        if (Platform.movement.isDriven) return false
        if (showInputs && Platform.movement.isKeyDown(key)) return true
        return when (key) {
            MoveKey.SNEAK -> showInputs && Platform.player.isSneaking
            MoveKey.SPRINT -> showInputs && Platform.movement.isSprinting
            else -> false
        }
    }

    private fun pressProgress(id: KeyId, isDown: Boolean, example: Boolean): Float {
        val target = if (isDown) 1f else 0f
        if (example) return target
        val anim = keyAnims.getValue(id)
        if (!pressAnimation.value) {
            anim.set(target)
            return target
        }
        anim.animateTo(target)
        return anim.get()
    }

    private fun drawTextKey(
        x: Float,
        y: Float,
        w: Float,
        h: Float,
        label: String,
        textSize: Float,
        id: KeyId,
        isDown: Boolean,
        example: Boolean,
        colors: GlassColors,
    ) {
        val t = pressProgress(id, isDown, example)
        drawGlassCell(x, y, w, h, t, colors)

        val font = HudFontContext.font
        val cx = x + w / 2f
        val ty = Render.centerY(y, h, textSize, font)
        drawLabel(label, cx, ty, textSize, t, font, colors)
    }

    private fun drawSpaceKey(x: Float, y: Float, w: Float, h: Float, isDown: Boolean, example: Boolean, colors: GlassColors) {
        val t = pressProgress(KeyId.SPACE, isDown, example)
        drawGlassCell(x, y, w, h, t, colors, showPill = false)

        val barColor = lerpColor(colors.textIdle, colors.accent, t)
        if (barColor.alpha == 0) return
        val bw = lerp(SPACE_BAR_IDLE_W, SPACE_BAR_ACTIVE_W, t)
        val bx = centered(x, w, bw)
        val by = centered(y, h, SPACE_BAR_H)
        if (textShadow.value) Render.rect(bx + 0.75f, by + 0.75f, bw, SPACE_BAR_H, shadowOf(barColor), SPACE_BAR_H / 2f)
        Render.rect(bx, by, bw, SPACE_BAR_H, barColor, SPACE_BAR_H / 2f)
    }

    private fun drawGlassCell(x: Float, y: Float, w: Float, h: Float, t: Float, colors: GlassColors, showPill: Boolean = true) {
        val radius = Glass.BUTTON.radius
        if (colors.keyBg.alpha > 0) Render.rect(x, y, w, h, colors.keyBg, radius)
        if (t.isVisible && colors.accent.alpha > 0) Render.rect(x, y, w, h, washColor(colors.accent, t), radius)
        val border = lerpColor(colors.border, colors.accent, t)
        if (border.alpha > 0) Render.hollowRect(x, y, w, h, 1f, border, radius)
        if (showPill && t.isVisible && colors.accent.alpha > 0) {
            val pw = w * 0.44f * t
            Render.rect(
                centered(x, w, pw),
                y + h - PILL_HEIGHT - 1.5f,
                pw,
                PILL_HEIGHT,
                colors.accent.withAlpha((colors.accent.alpha * t).roundToInt()),
                PILL_HEIGHT / 2f,
            )
        }
    }

    private fun drawMouseBar(
        x: Float,
        y: Float,
        lmbDown: Boolean,
        rmbDown: Boolean,
        lmbCps: Int,
        rmbCps: Int,
        now: Long,
        example: Boolean,
        colors: GlassColors,
    ) {
        val lmbT = pressProgress(KeyId.LMB, lmbDown, example)
        val rmbT = pressProgress(KeyId.RMB, rmbDown, example)
        val radius = Glass.BUTTON.radius
        val centerX = x + STRIP_SIDE_W
        val rmbX = centerX + STRIP_CENTER_W

        if (colors.keyBg.alpha > 0) Render.rect(x, y, GRID_W, MOUSE_HEIGHT, colors.keyBg, radius)

        drawSegmentHighlight(x, y, STRIP_SIDE_W, x, y, lmbT, radius, colors)
        drawSegmentHighlight(rmbX, y, STRIP_SIDE_W, x, y, rmbT, radius, colors)

        val leftDiv = lerpColor(colors.border, colors.accent, lmbT)
        if (leftDiv.alpha > 0) Render.rect(centerX, y + 2f, 1f, MOUSE_HEIGHT - 4f, leftDiv)
        val rightDiv = lerpColor(colors.border, colors.accent, rmbT)
        if (rightDiv.alpha > 0) Render.rect(rmbX - 1f, y + 2f, 1f, MOUSE_HEIGHT - 4f, rightDiv)

        if (colors.border.alpha > 0) Render.hollowRect(x, y, GRID_W, MOUSE_HEIGHT, 1f, colors.border, radius)
        drawSegmentBorder(x, y, STRIP_SIDE_W, x, y, lmbT, radius, colors)
        drawSegmentBorder(rmbX, y, STRIP_SIDE_W, x, y, rmbT, radius, colors)

        val font = HudFontContext.font
        val ty = Render.centerY(y, MOUSE_HEIGHT, KEY_TEXT_SIZE, font)
        drawLabel(lmbCps.toString(), x + STRIP_SIDE_W / 2f, ty, KEY_TEXT_SIZE, lmbT, font, colors)
        radar.draw(centerX, y, now, example, colors, textShadow.value)
        drawLabel(rmbCps.toString(), rmbX + STRIP_SIDE_W / 2f, ty, KEY_TEXT_SIZE, rmbT, font, colors)
    }

    private fun drawSegmentHighlight(
        clipX: Float,
        clipY: Float,
        clipW: Float,
        barX: Float,
        barY: Float,
        t: Float,
        radius: Float,
        colors: GlassColors,
    ) {
        if (!t.isVisible || colors.accent.alpha == 0) return
        clipped(clipX, clipY, clipW, MOUSE_HEIGHT) {
            Render.rect(barX, barY, GRID_W, MOUSE_HEIGHT, washColor(colors.accent, t), radius)
        }
        val pw = clipW * 0.44f * t
        Render.rect(
            centered(clipX, clipW, pw),
            clipY + MOUSE_HEIGHT - PILL_HEIGHT - 1.5f,
            pw,
            PILL_HEIGHT,
            colors.accent.withAlpha((colors.accent.alpha * t).roundToInt()),
            PILL_HEIGHT / 2f,
        )
    }

    private fun drawSegmentBorder(
        clipX: Float,
        clipY: Float,
        clipW: Float,
        barX: Float,
        barY: Float,
        t: Float,
        radius: Float,
        colors: GlassColors,
    ) {
        if (!t.isVisible || colors.accent.alpha == 0) return
        clipped(clipX, clipY, clipW, MOUSE_HEIGHT) {
            Render.hollowRect(barX, barY, GRID_W, MOUSE_HEIGHT, 1f, colors.accent.withAlpha((colors.accent.alpha * t).roundToInt()), radius)
        }
    }

    private inline fun clipped(x: Float, y: Float, w: Float, h: Float, block: () -> Unit) {
        Render.pushScissor(x, y, w, h)
        try {
            block()
        } finally {
            Render.popScissor()
        }
    }

    private fun drawLabel(label: String, cx: Float, y: Float, size: Float, t: Float, font: Font, colors: GlassColors) {
        if (colors.perCharChroma) {
            val tx = cx - Render.textWidth(label, size, font) / 2f
            if (textShadow.value) Render.text(label, tx + 1f, y + 1f, size, shadowOf(colors.textActive), font)
            Render.chromaText(label, tx, y, size, customText, font)
            return
        }
        val fg = lerpColor(colors.textIdle, colors.textActive, t)
        if (fg.alpha == 0) return
        if (textShadow.value) Render.textCenteredShadow(label, cx, y, size, fg, font)
        else Render.textCentered(label, cx, y, size, fg, font)
    }

    private fun countCps(clicks: ArrayDeque<Long>, now: Long): Int {
        while (clicks.isNotEmpty() && now - clicks.first() > CPS_WINDOW_MS) clicks.removeFirst()
        return clicks.size
    }

    private fun washColor(accent: Color, t: Float): Color =
        accent.withAlpha((PRESSED_WASH_ALPHA * (accent.alpha / 255f) * t).roundToInt())

    private fun shadowOf(color: Color): Color = Color(color.red / 4, color.green / 4, color.blue / 4, color.alpha)

    private class MouseRadar {
        private var prevYaw = Float.NaN
        private var prevPitch = Float.NaN
        private var smoothX = 0.0
        private var smoothY = 0.0
        private var renderOx = 0.0
        private var renderOy = 0.0
        private val trailOx = DoubleArray(TRAIL_CAPACITY)
        private val trailOy = DoubleArray(TRAIL_CAPACITY)
        private val trailTime = LongArray(TRAIL_CAPACITY)
        private var trailHead = -1
        private var trailCount = 0

        fun reset() {
            prevYaw = Float.NaN
            prevPitch = Float.NaN
            smoothX = 0.0
            smoothY = 0.0
            renderOx = 0.0
            renderOy = 0.0
            trailHead = -1
            trailCount = 0
        }

        fun step(dt: Double, now: Long, trackRotation: Boolean) {
            var yawDelta = 0.0
            var pitchDelta = 0.0
            val hasSilentAim = Platform.movement.silentYaw != null || Platform.movement.silentPitch != null
            if ((trackRotation || hasSilentAim) && Platform.player.isInGame) {
                val yaw = Platform.movement.serverYaw
                val pitch = Platform.movement.serverPitch
                if (!prevYaw.isNaN()) {
                    val dy = (yaw - prevYaw).toDouble()
                    val dp = (pitch - prevPitch).toDouble()
                    if (abs(dy) < 120.0 && abs(dp) < 120.0) {
                        yawDelta = dy
                        pitchDelta = dp
                    }
                }
                prevYaw = yaw
                prevPitch = pitch
            } else {
                prevYaw = Float.NaN
                prevPitch = Float.NaN
            }

            val radiusX = (STRIP_CENTER_W - DOT_RADIUS * 2f - 4f) / 2.0
            val radiusY = (MOUSE_HEIGHT - DOT_RADIUS * 2f - 4f) / 2.0
            val aspectRatio = radiusX / radiusY

            val keep = 1.0 - expSmoothing(dt, MOUSE_DECAY_RATE)
            smoothX = (smoothX * keep + yawDelta * MOUSE_SENSITIVITY).coerceIn(-1.0, 1.0)
            smoothY = (smoothY * keep + pitchDelta * MOUSE_SENSITIVITY * aspectRatio).coerceIn(-1.0, 1.0)
            if (abs(smoothX) < 0.001) smoothX = 0.0
            if (abs(smoothY) < 0.001) smoothY = 0.0

            val targetOx = smoothX * radiusX
            val targetOy = smoothY * radiusY
            val prevOx = renderOx
            val prevOy = renderOy
            val ease = expSmoothing(dt, MOUSE_FOLLOW_RATE)
            renderOx += (targetOx - renderOx) * ease
            renderOy += (targetOy - renderOy) * ease
            if (abs(renderOx - targetOx) < 0.05) renderOx = targetOx
            if (abs(renderOy - targetOy) < 0.05) renderOy = targetOy

            val dx = renderOx - prevOx
            val dy = renderOy - prevOy
            val dist = hypot(dx, dy)
            if (dist < 0.01) return

            val steps = ceil(dist / TRAIL_SAMPLE_SPACING).toInt().coerceIn(1, MAX_SAMPLES_PER_UPDATE)
            for (s in 1..steps) {
                val frac = s.toDouble() / steps
                appendTrail(prevOx + dx * frac, prevOy + dy * frac, now)
            }
        }

        fun draw(areaX: Float, areaY: Float, now: Long, example: Boolean, colors: GlassColors, shadow: Boolean) {
            val dotColor = colors.accent
            if (dotColor.alpha == 0) return

            val cx = areaX + STRIP_CENTER_W / 2f
            val cy = areaY + MOUSE_HEIGHT / 2f

            val reticle = colors.border.withAlpha((colors.border.alpha * 0.55f).roundToInt())
            if (reticle.alpha > 0) {
                Render.rect(cx - 4f, cy - 0.5f, 8f, 1f, reticle)
                Render.rect(cx - 0.5f, cy - 3.5f, 1f, 7f, reticle)
            }

            if (!example && trailCount > 1) {
                var active = 0
                for (i in 1 until trailCount) {
                    if (now - trailTime[trailIndex(i)] >= TRAIL_FADE_MS) break
                    active++
                }
                val drawn = minOf(active, MAX_DRAWN_TRAIL_POINTS)
                for (bucket in drawn - 1 downTo 0) {
                    val first = 1 + bucket * active / drawn
                    val last = (bucket + 1) * active / drawn
                    val i = (first + last) / 2
                    val idx = trailIndex(i)
                    val samples = last - first + 1

                    val age = now - trailTime[idx]
                    val timeFrac = 1f - (age / TRAIL_FADE_MS).coerceAtMost(1f)
                    val posFrac = 1f - i.toFloat() / TRAIL_CAPACITY
                    val frac = timeFrac * posFrac
                    if (frac <= 0f) continue

                    val compensated = 1f - (1f - frac * 0.12f).pow(samples)
                    val alpha = (compensated * dotColor.alpha).roundToInt().coerceIn(0, 255)
                    if (alpha == 0) continue

                    drawDot(cx + trailOx[idx].toFloat(), cy + trailOy[idx].toFloat(), DOT_RADIUS, dotColor.withAlpha(alpha), shadow)
                }
            }

            drawDot(cx, cy, CENTER_DOT_RADIUS, colors.textIdle.withAlpha((colors.textIdle.alpha * 0.45f).roundToInt()), shadow)
            drawDot(if (example) cx else cx + renderOx.toFloat(), if (example) cy else cy + renderOy.toFloat(), DOT_RADIUS, dotColor, shadow)
        }

        private fun drawDot(cx: Float, cy: Float, radius: Float, color: Color, shadow: Boolean) {
            if (shadow) Render.circle(cx + 0.75f, cy + 0.75f, radius, shadowOf(color))
            Render.circle(cx, cy, radius, color)
        }

        private fun appendTrail(ox: Double, oy: Double, timeMs: Long) {
            trailHead = (trailHead + 1) % TRAIL_CAPACITY
            trailOx[trailHead] = ox
            trailOy[trailHead] = oy
            trailTime[trailHead] = timeMs
            if (trailCount < TRAIL_CAPACITY) trailCount++
        }

        private fun trailIndex(newestFirst: Int): Int {
            val index = trailHead - newestFirst
            return if (index < 0) index + TRAIL_CAPACITY else index
        }
    }
}
