package org.blackaddons.platform.impl.gui

import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.AbstractButton
import net.minecraft.client.gui.components.AbstractStringWidget
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.components.PlainTextButton
import net.minecraft.client.gui.navigation.ScreenRectangle
import net.minecraft.client.gui.screens.TitleScreen
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.contents.TranslatableContents
import org.blackaddons.api.ui.icon.LucideIcons
import org.blackaddons.api.ui.render.Render
import org.blackaddons.api.ui.theme.Fonts
import org.blackaddons.api.ui.theme.Theme
import org.blackaddons.core.ui.MenuLabels
import org.blackaddons.platform.impl.gui.TitleMenu.Role
import org.blackaddons.platform.impl.gui.TitleMenu.Slot
import org.blackaddons.platform.impl.gui.TitleMenu.sf
import org.blackaddons.platform.impl.gui.TitleMenu.si
import org.blackaddons.platform.ui.render.BakedGlass
import org.blackaddons.platform.ui.skin.GuiSkin
import java.util.IdentityHashMap
import kotlin.math.roundToInt

/**
 * Other mods' title screen widgets in our style, told apart by what they are and not by which mod adds them. A button
 * with words becomes a text entry, one without keeps its artwork in a cell like our icons, and a text link stays in its
 * corner in our font.
 */
internal object ForeignWidgets {

    private val bounds = IdentityHashMap<AbstractWidget, ScreenRectangle>()
    private var framed: AbstractWidget? = null

    fun reset() = bounds.clear()

    fun classify(widget: AbstractWidget): Slot? {
        val own = bounds.getOrPut(widget) { widget.rectangle }
        val label = MenuLabels.words(widget.message.string)
        val small = own.width <= TitleMenu.CELL && own.height <= TitleMenu.CELL
        return when {
            widget is PlainTextButton -> Slot(widget, Role.LINK, null, TitleMenu.ICON_FOREIGN, label)
            widget is AbstractStringWidget || (widget !is AbstractButton && !small) -> null
            widget !is AbstractButton || label.isEmpty() || own.width <= TitleMenu.CELL ->
                Slot(widget, Role.FOREIGN_ICON, null, TitleMenu.ICON_FOREIGN, label)
            else -> Slot(widget, Role.TEXT, LucideIcons.extras, TitleMenu.TEXT_FOREIGN, TitleMenu.entry(readable(widget, label)))
        }
    }

    private fun readable(widget: AbstractWidget, label: String): String {
        if (!MenuLabels.isRaw(label, (widget.message.contents as? TranslatableContents)?.key)) return label
        return MenuLabels.fromRaw(label).also { widget.message = Component.literal(it) }
    }

    private fun fit(own: ScreenRectangle): Float = sf(minOf(1f, TitleMenu.CELL / own.height.coerceAtLeast(1).toFloat()))

    fun cellWidth(widget: AbstractWidget): Int {
        val own = bounds[widget] ?: return si(TitleMenu.CELL)
        return maxOf(si(TitleMenu.CELL), (own.width * fit(own)).roundToInt())
    }

    @JvmStatic
    fun beginArt(widget: AbstractWidget, g: GuiGraphicsExtractor) {
        if (!TitleMenu.frames(widget)) return
        val own = bounds[widget] ?: return
        val fill = TitleMenu.cellFill(Theme.ACCENT, TitleMenu.hoverOf(widget))
        BakedGlass.fill(g, widget.x, widget.y, widget.width, widget.height, sf(Theme.RADIUS_SMALL), fill.rgb)
        val scale = fit(own)
        g.pose().pushMatrix()
        g.pose().translate(widget.x + widget.width / 2f, widget.y + widget.height / 2f)
        g.pose().scale(scale, scale)
        g.pose().translate(-(widget.x + own.width / 2f), -(widget.y + own.height / 2f))
        widget.setSize(own.width, own.height)
        GuiSkin.bareButtons = true
        framed = widget
    }

    @JvmStatic
    fun endArt(widget: AbstractWidget, g: GuiGraphicsExtractor) {
        if (framed !== widget) return
        framed = null
        GuiSkin.bareButtons = false
        widget.setSize(cellWidth(widget), si(TitleMenu.CELL))
        g.pose().popMatrix()
    }

    fun placeLinks(screen: TitleScreen, links: List<Slot>) = links.forEach { slot ->
        val own = bounds[slot.widget] ?: return@forEach
        val width = Render.textWidth(slot.label, sf(TitleMenu.LEGAL_TEXT), Fonts.regular).toInt() + 1
        val height = Render.textHeight(sf(TitleMenu.LEGAL_TEXT), Fonts.regular).toInt() + 1
        val left = own.left() < screen.width / 2
        val top = own.top() < screen.height / 2
        val shift = when {
            top && !left -> si(TitleMenu.EDGE) + si(TitleMenu.CELL)
            left && !top -> -(si(TitleMenu.EDGE) + si(TitleMenu.LEGAL_SIZE))
            else -> 0
        }
        slot.widget.setSize(width, height)
        slot.widget.setPosition(if (left) own.left() else own.right() - width, own.top() + shift)
    }
}
