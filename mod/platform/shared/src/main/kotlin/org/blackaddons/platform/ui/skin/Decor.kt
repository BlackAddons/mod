package org.blackaddons.platform.ui.skin

import com.mojang.blaze3d.platform.NativeImage
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.texture.DynamicTexture
import net.minecraft.resources.Identifier
import org.blackaddons.api.ui.theme.GlassDecor
import org.blackaddons.api.ui.theme.Theme
import org.blackaddons.core.log.Log
import org.blackaddons.platform.util.modId
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp

/**
 * [GlassDecor] marks of vanilla textures as runtime textures, read through the resource manager so resource packs
 * apply. Made once per texture region and theme. Render thread only.
 *
 * shortcut: a resource pack switch keeps the old marks until the theme changes or the game restarts; hook a reload
 * listener if that comes up.
 */
internal object Decor {

    /** The texture held only panel and frames: draw nothing. */
    val EMPTY: Identifier = modId("decor/empty")

    /**
     * What a region bakes into: [GlassDecor] marks, or one class of a sprite's pixels in white to tint. The gray
     * classes are vanilla's container [PANEL] gray (198), its [SHADOW] gray (139), white [LIGHT] and any other
     * [DARK] gray; [TINT] is every colored pixel, and [TINT_LIGHT] the same with its lightness as alpha, so a dark tint
     * under a light one keeps the shading. [KEEP] is the sprite in its own colors minus both container grays.
     */
    enum class Mark { LIFT, SHAPE, OUTLINE, GLOW, PANEL, SHADOW, LIGHT, DARK, TINT, TINT_LIGHT, KEEP }

    private data class Key(val texture: Identifier, val u: Int, val v: Int, val w: Int, val h: Int, val holes: Int, val mark: Mark)

    private val made = HashMap<Key, Identifier?>()
    private var madeFor = 0L
    private var nextId = 0

    /**
     * The marks of a blit's texture region, logical units as passed to the blit. [holes] are slot centers inside the
     * region. Null when the texture can't be read, so the caller keeps vanilla's.
     */
    fun region(
        texture: Identifier, u: Int, v: Int, w: Int, h: Int, texW: Int, texH: Int, holes: IntArray,
    ): Identifier? = region(texture, u, v, w, h, texW, texH, holes, Mark.LIFT)

    private fun region(
        texture: Identifier, u: Int, v: Int, w: Int, h: Int, texW: Int, texH: Int, holes: IntArray, mark: Mark,
    ): Identifier? {
        val theme = (Theme.BACKGROUND.rgb.toLong() shl 32) or (Theme.BORDER.rgb.toLong() and 0xFFFFFFFFL)
        if (theme != madeFor) {
            clear()
            madeFor = theme
        }
        val key = Key(texture, u, v, w, h, holes.contentHashCode(), mark)
        if (key in made) return made[key]
        return make(texture, u, v, w, h, texW, texH, holes, mark).also { made[key] = it }
    }

    /** A GUI sprite drawn at its own size, for icon buttons whose frame becomes glass. */
    fun sprite(sprite: Identifier, w: Int, h: Int): Identifier? = spriteRegion(sprite, w, h, Mark.LIFT)

    /** A GUI sprite's shape in white, to tint with a theme color (page arrows). */
    fun silhouette(sprite: Identifier, w: Int, h: Int): Identifier? = spriteRegion(sprite, w, h, Mark.SHAPE)

    /** A GUI sprite's dark outline pixels in white, for an edge tint (list arrows). */
    fun outline(sprite: Identifier, w: Int, h: Int): Identifier? = spriteRegion(sprite, w, h, Mark.OUTLINE)

    /** A GUI sprite's shape blurred into a soft white halo, baked at [GLOW_SCALE] times its size for smooth edges. */
    fun glow(sprite: Identifier, w: Int, h: Int): Identifier? = spriteRegion(sprite, w, h, Mark.GLOW)

    /** One [Mark] of a GUI sprite at its own size. */
    fun mark(sprite: Identifier, w: Int, h: Int, mark: Mark): Identifier? = spriteRegion(sprite, w, h, mark)

    private fun spriteRegion(sprite: Identifier, w: Int, h: Int, mark: Mark): Identifier? =
        region(sprite.withPath { "textures/gui/sprites/$it.png" }, 0, 0, w, h, w, h, NO_HOLES, mark)

    /** One pixel of a GUI sprite at its own scale, or null when it can't be read. */
    fun color(sprite: Identifier, x: Int, y: Int): Int? {
        val texture = sprite.withPath { "textures/gui/sprites/$it.png" }
        return try {
            Minecraft.getInstance().resourceManager.getResource(texture).orElse(null)?.open()?.use(NativeImage::read)?.use {
                it.getPixel(x.coerceIn(0, it.width - 1), y.coerceIn(0, it.height - 1))
            }
        } catch (e: Exception) {
            Log.main.warn("Custom UI can't read $texture, keeping the vanilla sprite", e)
            null
        }
    }

    private fun make(
        texture: Identifier, u: Int, v: Int, w: Int, h: Int, texW: Int, texH: Int, holes: IntArray, mark: Mark,
    ): Identifier? {
        val mc = Minecraft.getInstance()
        val image = try {
            mc.resourceManager.getResource(texture).orElse(null)?.open()?.use(NativeImage::read) ?: return null
        } catch (e: Exception) {
            Log.main.warn("Custom UI can't read $texture, keeping the vanilla texture", e)
            return null
        }
        image.use {
            val sx = it.width / texW.toFloat()
            val sy = it.height / texH.toFloat()
            val x0 = (u * sx).toInt()
            val y0 = (v * sy).toInt()
            val rw = minOf((w * sx).toInt(), it.width - x0)
            val rh = minOf((h * sy).toInt(), it.height - y0)
            if (rw <= 0 || rh <= 0) return null
            val px = IntArray(rw * rh) { i -> it.getPixel(x0 + i % rw, y0 + i / rw) }
            val scaled = IntArray(holes.size) { i -> (holes[i] * if (i % 2 == 0) sx else sy).toInt() }
            val ow = if (mark == Mark.GLOW) rw * GLOW_SCALE else rw
            val marks = when (mark) {
                Mark.SHAPE -> IntArray(px.size) { i -> px[i] or WHITE }
                Mark.OUTLINE -> IntArray(px.size) { i ->
                    if (px[i] ushr 24 != 0 && lum(px[i]) < OUTLINE_LUM) px[i] or WHITE else 0
                }
                Mark.GLOW -> glow(px, rw, rh)
                Mark.KEEP -> IntArray(px.size) { i -> if (gray(px[i]) == Mark.PANEL || gray(px[i]) == Mark.SHADOW) 0 else px[i] }
                Mark.TINT_LIGHT -> IntArray(px.size) { i ->
                    if (gray(px[i]) != null) 0 else (minOf(lum(px[i]) * 255 / TINT_FULL_LUM, 255) shl 24) or WHITE
                }
                Mark.PANEL, Mark.SHADOW, Mark.LIGHT, Mark.DARK, Mark.TINT ->
                    IntArray(px.size) { i -> if (gray(px[i]) == mark.takeIf { it != Mark.TINT }) px[i] or WHITE else 0 }
                Mark.LIFT -> GlassDecor.lift(px, rw, rh, scaled, Theme.BACKGROUND.rgb, Theme.BORDER.rgb) ?: return EMPTY
            }
            val out = NativeImage(ow, marks.size / ow, false)
            for (i in marks.indices) out.setPixel(i % ow, i / ow, marks[i])
            val id = modId("decor/${nextId++}")
            mc.textureManager.register(id, DynamicTexture({ "blackaddons-decor" }, out))
            return id
        }
    }

    /* The gray class of an opaque pixel, or null for a colored one (TINT); transparent pixels never match a mark. */
    private fun gray(c: Int): Mark? {
        if (c ushr 24 == 0) return Mark.LIFT
        val r = c shr 16 and 0xFF
        val g = c shr 8 and 0xFF
        val b = c and 0xFF
        if (maxOf(r, g, b) - minOf(r, g, b) > GRAY_SPREAD) return null
        val l = lum(c)
        return when {
            abs(l - PANEL_GRAY) <= GRAY_SPREAD -> Mark.PANEL
            abs(l - SHADOW_GRAY) <= GRAY_SPREAD -> Mark.SHADOW
            l >= LIGHT_LUM -> Mark.LIGHT
            else -> Mark.DARK
        }
    }

    private fun lum(c: Int): Int = ((c shr 16 and 0xFF) * 299 + (c shr 8 and 0xFF) * 587 + (c and 0xFF) * 114) / 1000

    /* The alpha upscaled by GLOW_SCALE, then a separable Gaussian blur of GLOW_SIGMA source pixels. */
    private fun glow(px: IntArray, w: Int, h: Int): IntArray {
        val sw = w * GLOW_SCALE
        val sh = h * GLOW_SCALE
        val sigma = GLOW_SIGMA * GLOW_SCALE
        val radius = ceil(sigma * 3).toInt()
        val kernel = FloatArray(radius * 2 + 1) { exp(-((it - radius) * (it - radius)) / (2 * sigma * sigma)) }
        val sum = kernel.sum()
        for (i in kernel.indices) kernel[i] /= sum
        val src = FloatArray(sw * sh) { i -> (px[(i / sw / GLOW_SCALE) * w + (i % sw) / GLOW_SCALE] ushr 24) / 255f }
        val across = FloatArray(src.size)
        for (y in 0 until sh) for (x in 0 until sw) {
            var a = 0f
            for (k in kernel.indices) {
                val xx = x + k - radius
                if (xx in 0 until sw) a += kernel[k] * src[y * sw + xx]
            }
            across[y * sw + x] = a
        }
        return IntArray(src.size) { i ->
            val x = i % sw
            val y = i / sw
            var a = 0f
            for (k in kernel.indices) {
                val yy = y + k - radius
                if (yy in 0 until sh) a += kernel[k] * across[yy * sw + x]
            }
            ((a.coerceIn(0f, 1f) * 255).toInt() shl 24) or WHITE
        }
    }

    private fun clear() {
        val textures = Minecraft.getInstance().textureManager
        for (id in made.values) if (id != null && id !== EMPTY) textures.release(id)
        made.clear()
    }

    private val NO_HOLES = IntArray(0)
    private const val WHITE = 0xFFFFFF
    private const val GLOW_SCALE = 4
    private const val GLOW_SIGMA = 0.75f
    private const val PANEL_GRAY = 198
    private const val SHADOW_GRAY = 139
    private const val LIGHT_LUM = 240
    private const val GRAY_SPREAD = 12
    private const val TINT_FULL_LUM = 140
    private const val OUTLINE_LUM = 30
}
