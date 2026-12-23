package org.blackaddons.platform.ui.skin

import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.resources.Identifier
import net.minecraft.util.ARGB
import org.blackaddons.api.ui.anim.AnimationMap
import org.blackaddons.api.ui.theme.Glass
import org.blackaddons.api.ui.theme.GlassCheck
import org.blackaddons.api.ui.theme.Theme
import org.blackaddons.api.util.color.fade
import org.blackaddons.platform.compat.GUI_TEXTURED
import org.blackaddons.platform.compat.currentScreen
import org.blackaddons.platform.impl.gui.MinecraftWindow
import org.blackaddons.platform.ui.render.BakedGlass
import org.blackaddons.platform.ui.render.BakedGlass.Corner
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * Vanilla GUI sprites in [Glass], looked up by sprite id: widgets on any screen, the sprites container screens, menus,
 * toasts and tooltips draw, and the hotbar, effect and boss bar sprites of the HUD. The `blitSprite` mixins call
 * [sprite] and [partSprite]; unknown sprites cost one map lookup. Render thread only.
 */
object GuiSkin {

    @JvmField var widgets = false
    @JvmField var minecraftScreensOnly = false
    @JvmField var toasts = false
    @JvmField var menus = false
    @JvmField var tooltips = false
    @JvmField var hotbar = false
    @JvmField var bossBar = false

    /* Set while a widget draws over a background of ours, which its vanilla button sprite would cover. */
    @JvmField var bareButtons = false

    private enum class Group { WIDGET, CONTAINER, TOAST, MENU, TOOLTIP, HOTBAR, BOSS_BAR }

    private enum class Kind { PANEL, ICON, ARROW, OUTLINE, HIDE, HOTBAR, OFFHAND_LEFT, OFFHAND_RIGHT, BAR, TAB, CHECKBOX, CHECKMARK, SLOT, GLASS_ARROW, RECOLOR, DISABLED_SLOT, GLASS_TRACK, GLASS_FILL }

    private enum class Edge { DOWN, UP, RIGHT, LEFT }

    /* How a sprite with vanilla's container gray baked in is repainted, mark by mark. */
    private enum class Recipe { TRADE_ARROW, ERROR, PROGRESS_ARROW, KEEP, DANGER }

    private class Skin(
        val group: Group,
        val style: Glass = Glass.BUTTON,
        val kind: Kind = Kind.PANEL,
        val lit: Boolean = false,
        val dim: Boolean = false,
        val danger: Boolean = false,
        val inset: Int = 0,
        val selected: Boolean = false,
        val edge: Edge = Edge.DOWN,
        val overlap: Int = 0,
        val bar: Boolean = true,
        val corner: Corner? = null,
        val color: Int = 0,
        val channel: Int = 0,
        val recipe: Recipe = Recipe.KEEP,
    )

    private val NONE = Skin(Group.WIDGET)
    private val skins = HashMap<Identifier, Skin>()
    private val hovers = AnimationMap<Long>()
    private val checks = AnimationMap<Long>(GlassCheck.DURATION_MS, settled = true)
    private var checkScreen: Screen? = null
    private var scopeScreen: Screen? = null
    private var scopeVanilla = true

    /** True when [id] would be drawn as glass right now. */
    fun skins(id: Identifier): Boolean = skinFor(id) != null

    /** True when the sprite was drawn as glass and vanilla's draw should be skipped. */
    fun sprite(g: GuiGraphicsExtractor, id: Identifier, x: Int, y: Int, w: Int, h: Int, color: Int): Boolean {
        if (bareButtons && id.namespace == Identifier.DEFAULT_NAMESPACE && id.path.startsWith("widget/button")) return true
        val skin = skinFor(id) ?: return false
        if (skin.kind == Kind.BAR) return false
        val alpha = (color ushr 24) / 255f * if (skin.dim) DIM else 1f
        val i = skin.inset
        when (skin.kind) {
            Kind.PANEL -> SkinGlass.draw(g, x + i, y + i, w - i * 2, h - i * 2, skin.style, hover(skin, x, y, w, h), alpha)
            Kind.ICON -> {
                val icon = Decor.sprite(id, w, h) ?: return false
                SkinGlass.draw(g, x, y, w, h, skin.style, hover(skin, x, y, w, h), alpha)
                if (icon !== Decor.EMPTY) g.blit(GUI_TEXTURED, icon, x, y, 0f, 0f, w, h, w, h, w, h, ARGB.white(alpha))
            }
            Kind.ARROW -> {
                val shape = Decor.silhouette(id, w, h) ?: return false
                val tint = if (skin.lit) Theme.ACCENT.rgb else Theme.TEXT_SECONDARY.rgb
                g.blit(GUI_TEXTURED, shape, x, y, 0f, 0f, w, h, w, h, w, h, fade(tint, alpha))
            }
            Kind.GLASS_ARROW -> return glassArrow(g, id, x, y, w, h, skin, if (color and RGB != RGB) alpha * DISABLED else alpha)
            Kind.RECOLOR -> return recolor(g, id, x, y, w, h, 0, 0, w, h, skin.recipe, alpha)
            Kind.GLASS_TRACK -> glassTrack(g, x, y, w, h, alpha)
            Kind.GLASS_FILL -> {
                glassTrack(g, x - 1, y, BUNDLE_BAR_WIDTH, h, alpha)
                glassFill(g, x, y + 1, w, h - 2, fillColor(skin), alpha)
                return true
            }
            Kind.DISABLED_SLOT -> {
                if (!ContainerGlass.paintsCurrent()) SkinGlass.draw(g, x + 1, y + 1, w - 2, h - 2, Glass.CELL, alpha = alpha)
                val r = Glass.CELL.radius
                BakedGlass.fill(g, x + 1, y + 1, w - 2, h - 2, r, fade(Theme.TEXT_DISABLED.rgb, DISABLED_FILL * alpha))
                BakedGlass.border(g, x + 1, y + 1, w - 2, h - 2, r, 1f, fade(Theme.TEXT_DISABLED.rgb, DISABLED_EDGE * alpha))
            }
            Kind.OUTLINE -> {
                val side = w - i * 2
                BakedGlass.border(g, x + i, y + i, side, side, Theme.RADIUS_SMALL, 1f, fade(Theme.ACCENT.rgb, alpha))
            }
            Kind.HIDE -> {}
            Kind.HOTBAR -> {
                SkinGlass.panel(g, x, y, w, h, Theme.RADIUS_SMALL, alpha)
                for (slot in 0 until HOTBAR_SLOTS) SkinGlass.draw(g, x + 3 + slot * 20, y + 3, ITEM, ITEM, Glass.CELL, alpha = alpha)
            }
            Kind.OFFHAND_LEFT -> slot(g, x + 3, y + 4, alpha)
            Kind.OFFHAND_RIGHT -> slot(g, x + w - 3 - ITEM, y + 4, alpha)
            Kind.BAR -> {}
            Kind.TAB -> tab(g, x, y, w, h, skin, alpha)
            Kind.CHECKBOX -> checkbox(g, x, y, w, h, skin, alpha)
            Kind.CHECKMARK -> BakedGlass.check(g, x, y + (h - w) / 2, w, fade(Theme.ACCENT.rgb, alpha))
            Kind.SLOT -> when {
                ContainerGlass.paintsCurrent() -> {}
                w == h -> SkinGlass.draw(g, x + 1, y + 1, w - 2, h - 2, Glass.CELL, alpha = alpha)
                else -> return false
            }
        }
        if (skin.danger) BakedGlass.fill(g, x, y, w, h, skin.style.radius, fade(Theme.DANGER.rgb, DANGER_ALPHA * alpha))
        return true
    }

    /**
     * The part-of-a-sprite overload, which the boss bar and the furnace and brewing progress fill with: the region at
     * [u], [v] of a [spriteW] x [spriteH] sprite. True when drawn as glass.
     */
    fun partSprite(
        g: GuiGraphicsExtractor, id: Identifier, spriteW: Int, spriteH: Int, u: Int, v: Int, x: Int, y: Int, w: Int, h: Int,
        color: Int,
    ): Boolean {
        val skin = skinFor(id) ?: return false
        val alpha = (color ushr 24) / 255f
        if (skin.kind == Kind.RECOLOR) return recolor(g, id, x, y, w, h, u, v, spriteW, spriteH, skin.recipe, alpha)
        if (skin.kind == Kind.GLASS_FILL) {
            val scale = (spriteW - 2) / spriteW.toFloat()
            val start = x - u + 1 + (u * scale).roundToInt()
            val width = (w * scale).roundToInt()
            glassFill(g, start, y + 1, if (u == 0 && width > 0) maxOf(width, h - 2) else width, h - 2, fillColor(skin), alpha)
            return true
        }
        if (skin.kind == Kind.SLOT) {
            if (ContainerGlass.paintsCurrent()) return true
            for (cy in 0 until h / SLOT) for (cx in 0 until w / SLOT) {
                SkinGlass.draw(g, x + cx * SLOT + 1, y + cy * SLOT + 1, ITEM, ITEM, Glass.CELL, alpha = alpha)
            }
            return true
        }
        if (skin.kind != Kind.BAR) return false
        val argb = if (skin.color == 0) SkinGlass.tone(Theme.TRACK.rgb) else skin.color
        BakedGlass.fill(g, x, y, w, h, h / 2f, fade(argb, alpha))
        return true
    }

    private fun skinFor(id: Identifier): Skin? {
        val skin = skins.getOrPut(id) { skinOf(id) ?: NONE }
        return if (skin === NONE || !applies(skin)) null else skin
    }

    private fun applies(skin: Skin): Boolean = when (skin.group) {
        Group.WIDGET -> widgets && inScope()
        Group.CONTAINER -> ContainerGlass.enabled
        Group.TOAST -> toasts
        Group.MENU -> menus
        Group.TOOLTIP -> tooltips
        Group.HOTBAR -> hotbar
        Group.BOSS_BAR -> bossBar
    }

    private fun hover(skin: Skin, x: Int, y: Int, w: Int, h: Int): Float = hovers[rect(x, y, w, h), skin.lit]

    private fun slot(g: GuiGraphicsExtractor, x: Int, y: Int, alpha: Float) {
        SkinGlass.panel(g, x - 3, y - 3, ITEM + 6, ITEM + 6, Theme.RADIUS_SMALL, alpha)
        SkinGlass.draw(g, x, y, ITEM, ITEM, Glass.CELL, alpha = alpha)
    }

    /*
     * Tabs join their panel like the chat tabs: they stop flush at the panel's edge with only their outer corners
     * rounded (the rounded shape runs past the edge under a scissor), the selected one in the panel's own fill with an
     * accent bar on the edge.
     */
    private fun tab(g: GuiGraphicsExtractor, x: Int, y: Int, w: Int, h: Int, skin: Skin, alpha: Float) {
        val o = skin.overlap
        val r = Theme.RADIUS.toInt()
        val vx = if (skin.edge == Edge.LEFT) x + o else x
        val vy = if (skin.edge == Edge.UP) y + o else y
        val vw = if (skin.edge == Edge.LEFT || skin.edge == Edge.RIGHT) w - o else w
        val vh = if (skin.edge == Edge.UP || skin.edge == Edge.DOWN) h - o else h
        val shown = if (skin.selected) 1f else DIM + (1f - DIM) * hover(skin, x, y, w, h) / 2f
        val fill = fade(SkinGlass.tone(Glass.CARD.fill()), alpha * shown)
        g.enableScissor(vx, vy, vx + vw, vy + vh)
        when (skin.edge) {
            Edge.DOWN -> BakedGlass.fill(g, vx, vy, vw, vh + r, Theme.RADIUS, fill)
            Edge.UP -> BakedGlass.fill(g, vx, vy - r, vw, vh + r, Theme.RADIUS, fill)
            Edge.RIGHT -> BakedGlass.fill(g, vx, vy, vw + r, vh, Theme.RADIUS, fill)
            Edge.LEFT -> BakedGlass.fill(g, vx - r, vy, vw + r, vh, Theme.RADIUS, fill)
        }
        g.disableScissor()
        skin.corner?.let { c ->
            val cx = when (skin.edge) {
                Edge.RIGHT -> vx + vw
                Edge.LEFT -> vx - r
                else -> if (c.right) vx + vw - r else vx
            }
            val cy = when (skin.edge) {
                Edge.DOWN -> vy + vh
                Edge.UP -> vy - r
                else -> if (c.bottom) vy + vh - r else vy
            }
            BakedGlass.cornerFill(g, cx, cy, Theme.RADIUS, c, fill)
        }
        if (!skin.selected || !skin.bar) return
        val bar = fade(Theme.ACCENT.rgb, alpha)
        when (skin.edge) {
            Edge.DOWN -> BakedGlass.fill(g, vx + BAR_INSET, vy + vh - 1, vw - BAR_INSET * 2, 2, 1f, bar)
            Edge.UP -> BakedGlass.fill(g, vx + BAR_INSET, vy - 1, vw - BAR_INSET * 2, 2, 1f, bar)
            Edge.RIGHT -> BakedGlass.fill(g, vx + vw - 1, vy + BAR_INSET, 2, vh - BAR_INSET * 2, 1f, bar)
            Edge.LEFT -> BakedGlass.fill(g, vx - 1, vy + BAR_INSET, 2, vh - BAR_INSET * 2, 1f, bar)
        }
    }

    /*
     * Vanilla's arrow in the GlassCheck layers: its glow under surface glass and frost, its outline as the edge.
     * Join and move arrows share one rect, so [Skin.channel] keeps their hover easing apart.
     */
    private fun glassArrow(
        g: GuiGraphicsExtractor, id: Identifier, x: Int, y: Int, w: Int, h: Int, skin: Skin, alpha: Float,
    ): Boolean {
        val shape = Decor.silhouette(id, w, h) ?: return false
        val edge = Decor.outline(id, w, h) ?: return false
        val glow = Decor.glow(id, w, h) ?: return false
        val hover = hovers[rect(x, y, w, h) xor (skin.channel.toLong() shl 32), skin.lit]
        val glowArgb = GlassCheck.glow(hover)
        val edgeArgb =
            if (skin.danger) ARGB.srgbLerp(hover, GlassCheck.edge(0f, 0f), Theme.DANGER.rgb) else GlassCheck.edge(0f, hover)
        val tint = if (skin.danger) (glowArgb and OPAQUE) or (Theme.DANGER.rgb and RGB) else glowArgb
        blitWhole(g, glow, x, y, w, h, fade(tint, alpha))
        blitWhole(g, shape, x, y, w, h, fade(SkinGlass.tone(GlassCheck.base()), alpha))
        blitWhole(g, shape, x, y, w, h, fade(GlassCheck.frost(0f, hover), alpha))
        blitWhole(g, edge, x, y, w, h, fade(edgeArgb, alpha))
        return true
    }

    /* A progress track in the GlassCheck look: surface glass, frost and the light edge, rounded at both ends. */
    private fun glassTrack(g: GuiGraphicsExtractor, x: Int, y: Int, w: Int, h: Int, alpha: Float) {
        val r = h / 2f
        BakedGlass.fill(g, x, y, w, h, r, fade(SkinGlass.tone(GlassCheck.base()), alpha))
        BakedGlass.fill(g, x, y, w, h, r, fade(GlassCheck.frost(0f, 0f), alpha))
        BakedGlass.border(g, x, y, w, h, r, 1f, fade(GlassCheck.edge(0f, 0f), alpha))
    }

    /* A progress pill with the GlassCheck glow ring in its own color, like a ticked checkbox. */
    private fun glassFill(g: GuiGraphicsExtractor, x: Int, y: Int, w: Int, h: Int, argb: Int, alpha: Float) {
        if (w <= 0) return
        val r = h / 2f
        val glow = (GlassCheck.glow(1f) and OPAQUE) or (argb and RGB)
        BakedGlass.border(g, x - 1, y - 1, w + 2, h + 2, r + 1f, 1f, fade(glow, (argb ushr 24) / 255f * alpha))
        BakedGlass.fill(g, x, y, w, h, r, fade(argb, alpha))
    }

    /* Accent fill; a full bundle in danger; the XP a trade would add as a faint accent. */
    private fun fillColor(skin: Skin): Int = when {
        skin.danger -> Theme.DANGER.rgb
        skin.dim -> fade(Theme.ACCENT.rgb, PREVIEW_ALPHA)
        else -> Theme.ACCENT.rgb
    }

    /* The region at u, v of a sw x sh sprite, its container grays dropped and its marks in theme colors. */
    private fun recolor(
        g: GuiGraphicsExtractor, id: Identifier, x: Int, y: Int, w: Int, h: Int, u: Int, v: Int, sw: Int, sh: Int,
        recipe: Recipe, alpha: Float,
    ): Boolean {
        if (Decor.mark(id, sw, sh, Decor.Mark.KEEP) == null) return false
        when (recipe) {
            Recipe.TRADE_ARROW -> {
                layer(g, id, Decor.Mark.PANEL, Theme.TEXT_SECONDARY.rgb, x, y, w, h, u, v, sw, sh, alpha)
                danger(g, id, x, y, w, h, u, v, sw, sh, alpha)
            }
            Recipe.ERROR -> {
                layer(g, id, Decor.Mark.SHADOW, Theme.TEXT_MUTED.rgb, x, y, w, h, u, v, sw, sh, alpha)
                danger(g, id, x, y, w, h, u, v, sw, sh, alpha)
            }
            Recipe.PROGRESS_ARROW -> {
                layer(g, id, Decor.Mark.LIGHT, Theme.ACCENT.rgb, x, y, w, h, u, v, sw, sh, alpha)
                layer(g, id, Decor.Mark.DARK, ARGB.scaleRGB(Theme.ACCENT.rgb, SHADE), x, y, w, h, u, v, sw, sh, alpha)
            }
            Recipe.KEEP -> layer(g, id, Decor.Mark.KEEP, -1, x, y, w, h, u, v, sw, sh, alpha)
            Recipe.DANGER -> danger(g, id, x, y, w, h, u, v, sw, sh, alpha)
        }
        return true
    }

    /* Vanilla's red with its shading kept: the dark danger tone under the light one, faded by each pixel's lightness. */
    private fun danger(
        g: GuiGraphicsExtractor, id: Identifier, x: Int, y: Int, w: Int, h: Int, u: Int, v: Int, sw: Int, sh: Int,
        alpha: Float,
    ) {
        layer(g, id, Decor.Mark.TINT, ARGB.scaleRGB(Theme.DANGER.rgb, SHADE), x, y, w, h, u, v, sw, sh, alpha)
        layer(g, id, Decor.Mark.TINT_LIGHT, Theme.DANGER.rgb, x, y, w, h, u, v, sw, sh, alpha)
    }

    private fun layer(
        g: GuiGraphicsExtractor, id: Identifier, mark: Decor.Mark, argb: Int, x: Int, y: Int, w: Int, h: Int, u: Int,
        v: Int, sw: Int, sh: Int, alpha: Float,
    ) {
        val texture = Decor.mark(id, sw, sh, mark) ?: return
        g.blit(GUI_TEXTURED, texture, x, y, u.toFloat(), v.toFloat(), w, h, sw, sh, fade(argb, alpha))
    }

    private fun blitWhole(g: GuiGraphicsExtractor, texture: Identifier, x: Int, y: Int, w: Int, h: Int, argb: Int) =
        g.blit(GUI_TEXTURED, texture, x, y, 0f, 0f, w, h, w, h, w, h, argb)

    /* The shared GlassCheck; vanilla only highlights a focused checkbox, ours also answers the mouse. */
    private fun checkbox(g: GuiGraphicsExtractor, x: Int, y: Int, w: Int, h: Int, skin: Skin, alpha: Float) {
        val mx = MinecraftWindow.mouseX
        val my = MinecraftWindow.mouseY
        val hover = hovers[rect(x, y, w, h), skin.lit || (mx >= x && mx < x + w && my >= y && my < y + h)]
        val on = checked(rect(x, y, w, h), skin.selected)
        val size = minOf(w, h)
        val r = GlassCheck.RADIUS
        BakedGlass.border(g, x - 1, y - 1, w + 2, h + 2, r + 1f, 1f, fade(GlassCheck.glow(on), alpha))
        BakedGlass.fill(g, x, y, w, h, r, fade(SkinGlass.tone(GlassCheck.base()), alpha))
        BakedGlass.fill(g, x, y, w, h, r, fade(GlassCheck.frost(on, hover), alpha))
        BakedGlass.fill(g, x, y, w, h, r, fade(GlassCheck.accent(on), alpha))
        BakedGlass.border(g, x, y, w, h, r, 1f, fade(GlassCheck.edge(on, hover), alpha))
        if (on <= 0f) return
        g.enableScissor(x, y, x + ceil(size * on).toInt(), y + h)
        BakedGlass.check(g, x, y, size, fade(GlassCheck.mark(), alpha))
        g.disableScissor()
    }

    /* A box first seen on this screen starts settled. Keys are positions, so a scrolling list keeps adding them. */
    private fun checked(key: Long, selected: Boolean): Float {
        val screen = Minecraft.getInstance().currentScreen
        if (screen !== checkScreen || checks.size > MAX_CHECKS) {
            checks.clear()
            checkScreen = screen
        }
        return checks[key, selected]
    }

    /** Vanilla's dark toast text in the theme's colors, readable on glass. */
    fun toastText(color: Int): Int = when {
        !toasts -> color
        color == TOAST_TEXT -> Theme.TEXT_PRIMARY.rgb
        color == TOAST_TITLE -> Theme.ACCENT.rgb
        else -> color
    }

    /* Button Scope "Minecraft Screens": only screens vanilla ships, decided once per screen. */
    private fun inScope(): Boolean {
        if (!minecraftScreensOnly) return true
        val screen = Minecraft.getInstance().currentScreen
        if (screen !== scopeScreen) {
            scopeScreen = screen
            scopeVanilla = screen == null || screen.javaClass.name.startsWith("net.minecraft.")
        }
        return scopeVanilla
    }

    private fun skinOf(id: Identifier): Skin? {
        if (id.namespace != Identifier.DEFAULT_NAMESPACE) return null
        val p = id.path
        val lit = p.endsWith("_highlighted") || p.contains("_selected")
        val dim = p.endsWith("_disabled")
        val selected = p.contains("_selected")
        return when {
            p in TOASTS -> Skin(Group.TOAST, Glass.TOOLTIP)
            p == "tooltip/background" -> Skin(Group.TOOLTIP, Glass.TOOLTIP, inset = TOOLTIP_MARGIN)
            p == "tooltip/frame" -> Skin(Group.TOOLTIP, kind = Kind.HIDE)
            p.startsWith("widget/page_") -> Skin(Group.WIDGET, kind = Kind.ARROW, lit = lit)
            LIST_ARROWS.any(p::startsWith) -> Skin(
                Group.WIDGET, kind = Kind.GLASS_ARROW, lit = lit, danger = p.startsWith("world_list/error"),
                channel = p.removeSuffix("_highlighted").hashCode(),
            )
            p.startsWith("recipe_book/page_") -> Skin(Group.CONTAINER, kind = Kind.ARROW, lit = lit)
            p.startsWith("container/villager/trade_arrow") ->
                Skin(Group.CONTAINER, kind = Kind.RECOLOR, recipe = Recipe.TRADE_ARROW)
            p in ERRORS -> Skin(Group.CONTAINER, kind = Kind.RECOLOR, recipe = Recipe.ERROR)
            p in PROGRESS_ARROWS -> Skin(Group.CONTAINER, kind = Kind.RECOLOR, recipe = Recipe.PROGRESS_ARROW)
            p in PROGRESS_MARKS -> Skin(Group.CONTAINER, kind = Kind.RECOLOR)
            p == "container/villager/experience_bar_background" -> Skin(Group.CONTAINER, kind = Kind.GLASS_TRACK)
            p == "container/villager/experience_bar_current" -> Skin(Group.CONTAINER, kind = Kind.GLASS_FILL)
            p == "container/villager/experience_bar_result" -> Skin(Group.CONTAINER, kind = Kind.GLASS_FILL, dim = true)
            p == "container/bundle/bundle_progressbar_fill" -> Skin(Group.TOOLTIP, kind = Kind.GLASS_FILL)
            p == "container/bundle/bundle_progressbar_full" -> Skin(Group.TOOLTIP, kind = Kind.GLASS_FILL, danger = true)
            p == "container/bundle/bundle_progressbar_border" -> Skin(Group.TOOLTIP, kind = Kind.HIDE)
            p == "container/crafter/disabled_slot" -> Skin(Group.CONTAINER, kind = Kind.DISABLED_SLOT)
            p.startsWith("spectator/scroll_") -> Skin(Group.HOTBAR, kind = Kind.GLASS_ARROW, channel = p.hashCode())
            p == "spectator/close" -> Skin(Group.HOTBAR, kind = Kind.RECOLOR, recipe = Recipe.DANGER)
            WIDGET_CELLS.any(p::startsWith) -> Skin(Group.WIDGET, Glass.CELL)
            p.startsWith("widget/checkbox") ->
                Skin(Group.WIDGET, kind = Kind.CHECKBOX, lit = p.endsWith("_highlighted"), selected = selected)
            WIDGET_ICONS.any(p::startsWith) -> Skin(Group.WIDGET, kind = Kind.ICON, lit = lit, dim = dim)
            p == "icon/checkmark" -> Skin(Group.MENU, kind = Kind.CHECKMARK)
            p.startsWith("widget/tab") || p.startsWith("friends/tab") -> Skin(
                Group.WIDGET, kind = Kind.TAB, lit = p.endsWith("_highlighted") || p.endsWith("_focused"),
                selected = selected, bar = false,
            )
            WIDGETS.any(p::startsWith) -> Skin(Group.WIDGET, lit = lit, dim = dim)
            p == "popup/background" -> Skin(Group.MENU, Glass.TOOLTIP)
            p in MENU_PANELS -> Skin(Group.MENU, Glass.CARD)
            p == "friends/background_light" -> Skin(Group.MENU, Glass.CELL)
            p == "gamemode_switcher/slot" -> Skin(Group.MENU)
            p == "gamemode_switcher/selection" -> Skin(Group.MENU, kind = Kind.OUTLINE)
            p.startsWith("advancements/tab_") -> tabSkin(Group.MENU, selected, advancementEdge(p), advancementEnd(p))
            p == "hud/hotbar" -> Skin(Group.HOTBAR, kind = Kind.HOTBAR)
            p == "hud/hotbar_selection" -> Skin(Group.HOTBAR, kind = Kind.OUTLINE, inset = 2)
            p == "hud/hotbar_offhand_left" -> Skin(Group.HOTBAR, kind = Kind.OFFHAND_LEFT)
            p == "hud/hotbar_offhand_right" -> Skin(Group.HOTBAR, kind = Kind.OFFHAND_RIGHT)
            p in EFFECTS -> Skin(Group.HOTBAR, dim = p.endsWith("_ambient"))
            p.startsWith("boss_bar/") && !p.startsWith("boss_bar/notched_") -> bar(id, p.endsWith("_progress"))
            p.startsWith("container/creative_inventory/tab_") -> tabSkin(
                Group.CONTAINER, selected, if ("_top_" in p) Edge.DOWN else Edge.UP,
                when (p.last()) { '1' -> false; '7' -> true; else -> null },
            )
            p.startsWith("recipe_book/tab") ->
                Skin(Group.CONTAINER, kind = Kind.TAB, selected = selected, edge = Edge.RIGHT, overlap = if (selected) 3 else 5)
            p == "container/slot" || p == "container/horse/chest_slots" -> Skin(Group.CONTAINER, kind = Kind.SLOT)
            p == "container/bundle/slot_background" -> Skin(Group.TOOLTIP, Glass.CELL)
            p.startsWith("container/anvil/text_field") -> Skin(Group.CONTAINER, dim = dim)
            CELLS.any(p::startsWith) -> Skin(Group.CONTAINER, Glass.CELL, lit = lit, danger = "uncraftable" in p)
            ICONS.any(p::startsWith) -> Skin(Group.CONTAINER, kind = Kind.ICON, lit = lit)
            p.endsWith("/scroller") || p.endsWith("/scroller_disabled") || BUTTONS.any(p::startsWith) ->
                Skin(Group.CONTAINER, lit = lit, dim = dim)
            else -> null
        }
    }

    /* advancements/tab_<side>_<position>[_selected]: left and top tabs start a row, right and bottom ones end it. */
    private fun advancementEnd(p: String): Boolean? = when (p.removePrefix("advancements/tab_").split('_')[1]) {
        "left", "top" -> false
        "right", "bottom" -> true
        else -> null
    }

    /* A tab that sits flush with its panel's first or last corner ([end] null for neither) squares that corner off. */
    private fun tabSkin(group: Group, selected: Boolean, edge: Edge, end: Boolean?): Skin {
        val corner = end?.let {
            when (edge) {
                Edge.DOWN -> if (it) Corner.TOP_RIGHT else Corner.TOP_LEFT
                Edge.UP -> if (it) Corner.BOTTOM_RIGHT else Corner.BOTTOM_LEFT
                Edge.RIGHT -> if (it) Corner.BOTTOM_LEFT else Corner.TOP_LEFT
                Edge.LEFT -> if (it) Corner.BOTTOM_RIGHT else Corner.TOP_RIGHT
            }
        }
        return Skin(group, kind = Kind.TAB, selected = selected, edge = edge, overlap = 4, corner = corner)
    }

    private fun advancementEdge(p: String): Edge = when {
        "_above_" in p -> Edge.DOWN
        "_below_" in p -> Edge.UP
        "_left_" in p -> Edge.RIGHT
        else -> Edge.LEFT
    }

    /* The bar keeps its sprite's color, read from the middle of the sprite so resource packs apply. */
    private fun bar(id: Identifier, progress: Boolean): Skin? {
        if (!progress) return Skin(Group.BOSS_BAR, kind = Kind.BAR)
        val color = Decor.color(id, BAR_WIDTH / 2, BAR_HEIGHT / 2) ?: return null
        return Skin(Group.BOSS_BAR, kind = Kind.BAR, color = color or OPAQUE)
    }

    private fun rect(x: Int, y: Int, w: Int, h: Int): Long =
        ((x.toLong() and 0xFFFF) shl 48) or ((y.toLong() and 0xFFFF) shl 32) or ((w.toLong() and 0xFFFF) shl 16) or
            (h.toLong() and 0xFFFF)

    private val TOASTS = setOf(
        "toast/advancement", "toast/recipe", "toast/system", "toast/tutorial", "toast/now_playing",
        "friends/toast_background",
    )
    private val WIDGETS = listOf(
        "widget/button", "widget/realms_button", "widget/text_field", "widget/slider", "widget/scroller",
        "friends/button", "statistics/header",
    )
    private val LIST_ARROWS = listOf(
        "server_list/join", "server_list/move_", "world_list/", "transferable_list/", "statistics/sort_",
    )
    private val WIDGET_CELLS = listOf("widget/scroller_background", "widget/slot_frame")
    private val WIDGET_ICONS = listOf(
        "widget/cross_button", "widget/locked_button", "widget/unlocked_button", "dialog/warning_button",
        "social_interactions/report_button", "social_interactions/mute_button", "social_interactions/unmute_button",
        "friends/profile",
    )
    private val MENU_PANELS = setOf("social_interactions/background", "friends/background", "friends/background_dark")
    private val EFFECTS = setOf(
        "hud/effect_background", "hud/effect_background_ambient",
        "container/inventory/effect_background", "container/inventory/effect_background_ambient",
    )
    private val CELLS = listOf("recipe_book/slot_", "container/stonecutter/recipe", "container/loom/pattern")
    private val ICONS = listOf("recipe_book/button", "recipe_book/filter_", "recipe_book/furnace_filter_")
    private val ERRORS = setOf(
        "container/anvil/error", "container/smithing/error", "container/grindstone/error",
        "container/cartography_table/error", "container/villager/out_of_stock",
    )
    private val PROGRESS_ARROWS = setOf(
        "container/furnace/burn_progress", "container/blast_furnace/burn_progress", "container/smoker/burn_progress",
    )
    private val PROGRESS_MARKS = setOf(
        "container/furnace/lit_progress", "container/blast_furnace/lit_progress", "container/smoker/lit_progress",
        "container/brewing_stand/brew_progress", "container/brewing_stand/bubbles",
    )
    private val BUTTONS = listOf("container/enchanting_table/enchantment_slot", "container/beacon/button")

    private const val TOAST_TEXT = 0xFF000000.toInt()
    private const val TOAST_TITLE = 0xFF500050.toInt()
    private const val OPAQUE = 0xFF000000.toInt()
    private const val RGB = 0xFFFFFF
    private const val DIM = 0.55f
    private const val DANGER_ALPHA = 0.25f
    private const val DISABLED = 0.45f
    private const val DISABLED_FILL = 0.35f
    private const val DISABLED_EDGE = 0.7f
    private const val SHADE = 0.55f
    private const val PREVIEW_ALPHA = 0.4f
    private const val BUNDLE_BAR_WIDTH = 96
    private const val BAR_INSET = 4
    private const val MAX_CHECKS = 64
    private const val ITEM = 16
    private const val SLOT = 18
    private const val HOTBAR_SLOTS = 9
    private const val TOOLTIP_MARGIN = 9
    private const val BAR_WIDTH = 182
    private const val BAR_HEIGHT = 5
}
