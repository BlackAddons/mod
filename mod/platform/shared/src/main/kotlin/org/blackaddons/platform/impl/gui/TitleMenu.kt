package org.blackaddons.platform.impl.gui

import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents
import net.fabricmc.fabric.api.client.screen.v1.Screens
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.ImageButton
import net.minecraft.client.gui.screens.ConnectScreen
import net.minecraft.client.gui.screens.TitleScreen
import net.minecraft.client.multiplayer.ServerData
import net.minecraft.client.multiplayer.resolver.ServerAddress
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.contents.TranslatableContents
import org.blackaddons.api.Platform
import org.blackaddons.api.event.EventListener
import org.blackaddons.api.event.EventPriority
import org.blackaddons.api.ui.anim.DecayAnimation
import org.blackaddons.api.ui.icon.LucideIcons
import org.blackaddons.api.ui.icon.VectorIcon
import org.blackaddons.api.ui.render.Render
import org.blackaddons.api.ui.screen.UiManager
import org.blackaddons.api.ui.theme.Fonts
import org.blackaddons.api.util.I18n
import org.blackaddons.blackskija.backend.common.SkijaCompositor
import org.blackaddons.core.ui.screen.ClickGuiScreen
import org.blackaddons.platform.compat.shown
import org.blackaddons.platform.event.impl.RenderScreenEvent
import java.awt.Color
import java.util.Collections
import java.util.IdentityHashMap
import kotlin.math.roundToInt

/**
 * The clean title screen: text entries with icons in the middle, minor buttons as a row of icons under them, and the
 * legal lines behind a corner button. The vanilla widgets stay the source of truth: we move and draw them here, but
 * vanilla still handles their clicks, focus and narration, so buttons added by other mods end up in the layout too.
 */
internal object TitleMenu {

    enum class Title { BLACKADDONS, MINECRAFT, NONE }

    data class Options(
        val title: Title = Title.BLACKADDONS,
        val singleplayerText: Boolean = true,
        val hypixel: Boolean = true,
        val splash: Boolean = false,
        val confirmQuit: Boolean = false,
    )

    @Volatile
    var enabled = false

    @Volatile
    var options = Options()

    private val tr = I18n.scope("blackaddons.main_menu")

    private const val HYPIXEL_HOST = "mc.hypixel.net"
    private const val WEBSITE_URL = "https://dash.blackaddons.com"

    internal const val LOGO_SIZE = 64f
    internal const val LOGO_GAP = 6f
    internal const val LOGO_PATH = "assets/blackaddons/window_icon/large/512.png"
    internal const val TITLE_SIZE = 22f
    internal const val OUTLINE = 0.75f
    internal const val SHADOW_DROP = 1.5f
    internal const val VERSION_SIZE = 8f
    internal const val ITEM_SIZE = 13f
    internal const val ITEM_HEIGHT = 20
    private const val ITEM_GAP = 2
    internal const val ITEM_ICON = 12f
    internal const val ITEM_PAD = 10f
    internal const val CELL = 20
    private const val CELL_GAP = 4
    internal const val CELL_ICON = 12f
    private const val SECTION_GAP = 14
    internal const val TITLE_GAP = 14
    internal const val LEGAL_SIZE = 12
    internal const val LEGAL_TEXT = 8f
    internal const val LEGAL_LINE_GAP = 2f
    internal const val EDGE = 6
    internal const val UNDERLINE = 1.5f
    internal const val TOOLTIP_PAD_X = 5f
    internal const val TOOLTIP_PAD_Y = 3f
    internal const val TOOLTIP_GAP = 4f

    private const val IAS_LABEL = "In-Game Account Switcher"
    private const val COPYRIGHT_KEY = "title.credits"

    private const val LOGO_BOTTOM = 30 + 44 + 14

    internal enum class Role { TEXT, ICON, FOREIGN_ICON, BADGE, LINK, LEGAL_TOGGLE, LEGAL_LINK, CONFIRM, HIDDEN }

    internal class Slot(
        val widget: AbstractWidget,
        val role: Role,
        val icon: VectorIcon?,
        val order: Int,
        val label: String,
        val danger: Boolean = false,
    )

    internal class Own(val icon: VectorIcon?, val order: Int, val role: Role, val danger: Boolean = false)

    private val owned: MutableSet<AbstractWidget> = Collections.newSetFromMap(IdentityHashMap())
    private val framed: MutableSet<AbstractWidget> = Collections.newSetFromMap(IdentityHashMap())
    private val hover = IdentityHashMap<AbstractWidget, DecayAnimation>()
    internal var slots = emptyList<Slot>()
    internal var legalOpen = false
    private var quitConfirmOpen = false
    private val quitCard = ConfirmCard()

    private val ours = IdentityHashMap<AbstractWidget, Own>()

    /**
     * Game units per menu unit: the same factor as every BlackAddons window, so the menu follows the screen size, the
     * GUI Scale and the Interface Scale setting instead of shrinking on a large monitor.
     */
    private var scale = 1f

    internal fun sf(value: Float): Float = value * scale
    internal fun si(value: Int): Int = (value * scale).roundToInt()

    fun install() {
        ScreenEvents.AFTER_INIT.register { _, screen, _, _ ->
            if (screen is TitleScreen && enabled) addOwnButtons(screen)
        }
        EventListener(RenderScreenEvent::class.java, EventPriority.HIGH) {
            val screen = event.screen
            if (screen is TitleScreen && active(screen)) quitCard.draw()
        }.register()
    }

    @JvmStatic
    fun owns(widget: AbstractWidget): Boolean = enabled && widget in owned

    fun frames(widget: AbstractWidget): Boolean = enabled && widget in framed

    internal fun hoverOf(widget: AbstractWidget): Float = hover[widget]?.value ?: 0f

    @JvmStatic
    fun showLogo(): Boolean = !enabled || options.title == Title.MINECRAFT

    @JvmStatic
    fun showSplash(): Boolean = !enabled || options.splash

    @JvmStatic
    fun showVanillaExtras(): Boolean = !enabled

    /**
     * Places every widget before the screen extracts them. Runs every frame, because mods add buttons at any point of
     * init.
     */
    @JvmStatic
    fun arrange(screen: TitleScreen) {
        framed.clear()
        if (!active(screen)) {
            owned.clear()
            return
        }
        scale = UiManager.normalizedScale
        slots = Screens.getWidgets(screen).mapNotNull(::classify)
        owned.clear()
        slots.filter { it.role != Role.FOREIGN_ICON && it.role != Role.BADGE }.forEach { owned += it.widget }
        slots.filter { it.role == Role.FOREIGN_ICON }.forEach { framed += it.widget }
        layout(screen)
    }

    @JvmStatic
    fun drawUnderWidgets(screen: TitleScreen, graphics: GuiGraphicsExtractor) {
        if (active(screen)) draw(screen)
        TitleQuickToggles.draw(screen)
        SkijaCompositor.markScreenLayer(graphics)
    }

    private fun active(screen: TitleScreen) = enabled && Screens.getWidgets(screen).isNotEmpty()

    private fun addOwnButtons(screen: TitleScreen) {
        val buttons = Screens.getWidgets(screen)
        ours.clear()
        ForeignWidgets.reset()
        quitConfirmOpen = false
        if (options.hypixel) {
            buttons += own(tr("hypixel", "Hypixel"), Own(LucideIcons.swords, TEXT_HYPIXEL, Role.TEXT)) { connect(screen, HYPIXEL_HOST) }
        }
        buttons += own(tr("blackaddons", "BlackAddons"), Own(LucideIcons.sparkles, ICON_BLACKADDONS, Role.ICON)) { ClickGuiScreen.open() }
        buttons += own(tr("website", "Website"), Own(LucideIcons.globe, ICON_WEBSITE, Role.ICON)) { Platform.desktop.openUrl(WEBSITE_URL) }
        buttons += own(tr("legal", "Legal"), Own(LucideIcons.copyright, LEGAL, Role.LEGAL_TOGGLE)) { legalOpen = !legalOpen }
        if (options.confirmQuit) {
            val quit = Component.translatable("menu.quit").string
            buttons += own(quit, Own(LucideIcons.power, ICON_QUIT, Role.ICON, danger = true)) { quitConfirmOpen = !quitConfirmOpen }
            buttons += own(tr("cancel", "Cancel"), Own(null, CONFIRM_CANCEL, Role.CONFIRM)) { quitConfirmOpen = false }
            buttons += own(tr("quit", "Quit"), Own(null, CONFIRM_QUIT, Role.CONFIRM, danger = true)) { Minecraft.getInstance().stop() }
        }
    }

    private fun own(label: String, own: Own, onPress: () -> Unit): Button =
        Button.builder(Component.literal(label)) { onPress() }.bounds(0, 0, CELL, CELL).build()
            .also { ours[it] = own }

    private fun connect(screen: TitleScreen, host: String) {
        val mc = Minecraft.getInstance()
        ConnectScreen.startConnecting(
            screen, mc, ServerAddress.parseString(host), ServerData("Hypixel", host, ServerData.Type.OTHER), false, null,
        )
    }

    private const val TEXT_SINGLEPLAYER = 0
    private const val TEXT_MULTIPLAYER = 10
    private const val TEXT_HYPIXEL = 20
    internal const val TEXT_FOREIGN = 30
    private const val TEXT_OPTIONS = 40
    private const val ICON_SINGLEPLAYER = 100
    private const val ICON_REALMS = 110
    private const val ICON_FRIENDS = 120
    private const val ICON_ACCOUNTS = 125
    private const val ICON_MODS = 130
    private const val ICON_BLACKADDONS = 140
    private const val ICON_WEBSITE = 150
    internal const val ICON_FOREIGN = 160
    private const val ICON_LANGUAGE = 170
    private const val ICON_ACCESSIBILITY = 180
    private const val ICON_QUIT = 190
    private const val CONFIRM_CANCEL = 200
    private const val CONFIRM_QUIT = 210
    private const val LEGAL = 1000

    internal fun entry(label: String): String = label.trimEnd('.', '\u2026').trimEnd()

    private fun classify(widget: AbstractWidget): Slot? {
        val label = widget.message.string
        val entry = entry(label)
        if (TitleQuickToggles.owns(widget)) return null
        val own = ours[widget] ?: EssentialButtons.adopt(widget)?.also { ours[widget] = it }
        own?.let { return Slot(widget, it.role, it.icon, it.order, widget.message.string, it.danger) }
        val key = (widget.message.contents as? TranslatableContents)?.key
        if (!widget.shown && key != COPYRIGHT_KEY) return null
        if (widget is ImageButton && label == IAS_LABEL) {
            return Slot(widget, Role.ICON, LucideIcons.userRoundCog, ICON_ACCOUNTS, accountLabel(label))
        }
        if (widget.javaClass.simpleName == "FriendsButton") return Slot(widget, Role.ICON, LucideIcons.usersRound, ICON_FRIENDS, label)
        return when (key) {
            COPYRIGHT_KEY -> Slot(widget, Role.LEGAL_LINK, null, LEGAL + 1, label)
            "menu.singleplayer" ->
                if (options.singleplayerText) Slot(widget, Role.TEXT, LucideIcons.user, TEXT_SINGLEPLAYER, entry)
                else Slot(widget, Role.ICON, LucideIcons.user, ICON_SINGLEPLAYER, label)
            "menu.multiplayer" -> Slot(widget, Role.TEXT, LucideIcons.server, TEXT_MULTIPLAYER, entry)
            "menu.playdemo", "menu.resetdemo" -> Slot(widget, Role.TEXT, LucideIcons.user, TEXT_SINGLEPLAYER, entry)
            "menu.options" -> Slot(widget, Role.TEXT, LucideIcons.settings, TEXT_OPTIONS, entry)
            "menu.online" -> Slot(widget, Role.ICON, LucideIcons.cloud, ICON_REALMS, label)
            "modmenu.title" -> Slot(widget, Role.ICON, LucideIcons.extras, ICON_MODS, label)
            "options.language" -> Slot(widget, Role.ICON, LucideIcons.languages, ICON_LANGUAGE, label)
            "options.accessibility" -> Slot(widget, Role.ICON, LucideIcons.accessibility, ICON_ACCESSIBILITY, label)
            "menu.quit" ->
                if (options.confirmQuit) Slot(widget, Role.HIDDEN, null, ICON_QUIT, label)
                else Slot(widget, Role.ICON, LucideIcons.power, ICON_QUIT, label, danger = true)
            else -> ForeignWidgets.classify(widget)
        }
    }

    private fun accountLabel(fallback: String): String =
        Platform.session.username?.let { tr("account", "Account: %s", it) } ?: fallback

    internal fun texts() = slots.filter { it.role == Role.TEXT }.sortedBy { it.order }
    private fun icons() = slots.filter { it.role == Role.ICON || it.role == Role.FOREIGN_ICON }.sortedBy { it.order }

    private fun titleHeight(): Int = when (options.title) {
        Title.BLACKADDONS ->
            (sf(LOGO_SIZE) + sf(LOGO_GAP) + Render.textHeight(sf(TITLE_SIZE), Fonts.bold) + Render.textHeight(sf(VERSION_SIZE), Fonts.regular)).toInt() + si(TITLE_GAP)
        Title.MINECRAFT, Title.NONE -> 0
    }

    private fun blockHeight(texts: Int, icons: Int): Int {
        val listHeight = texts * si(ITEM_HEIGHT) + (texts - 1).coerceAtLeast(0) * si(ITEM_GAP)
        val rowHeight = if (icons == 0) 0 else si(CELL) + si(SECTION_GAP)
        return titleHeight() + listHeight + rowHeight
    }

    private fun sizeIcons(icons: List<Slot>): Int {
        icons.forEach { it.widget.setSize(if (it.role == Role.ICON) si(CELL) else ForeignWidgets.cellWidth(it.widget), si(CELL)) }
        return icons.sumOf { it.widget.width } + (icons.size - 1).coerceAtLeast(0) * si(CELL_GAP)
    }

    private fun layout(screen: TitleScreen) {
        val texts = texts()
        val icons = icons()
        val roomY = screen.height - 2f * EDGE - if (options.title == Title.MINECRAFT) LOGO_BOTTOM else 0
        scale *= minOf(1f, roomY / blockHeight(texts.size, icons.size), (screen.width - 2f * EDGE) / sizeIcons(icons))
        val block = blockHeight(texts.size, icons.size)
        val top = if (options.title == Title.MINECRAFT) {
            maxOf(LOGO_BOTTOM, (screen.height - block) / 2)
        } else {
            (screen.height - block) / 2
        }

        var y = top + titleHeight()
        texts.forEach { slot ->
            val width = (itemWidth(slot) + 0.5f).toInt()
            slot.widget.setSize(width, si(ITEM_HEIGHT))
            slot.widget.setPosition((screen.width - width) / 2, y)
            var badgeX = slot.widget.x + width
            slots.filter { it.role == Role.BADGE && it.order == slot.order }.forEach { badge ->
                badge.widget.setPosition(badgeX, y + (si(ITEM_HEIGHT) - badge.widget.height) / 2)
                badgeX += badge.widget.width + si(ITEM_GAP)
            }
            y += si(ITEM_HEIGHT) + si(ITEM_GAP)
        }

        val rowWidth = sizeIcons(icons)
        var x = (screen.width - rowWidth) / 2
        val rowY = y - si(ITEM_GAP) + si(SECTION_GAP)
        icons.forEach { slot ->
            slot.widget.setPosition(x, rowY)
            x += slot.widget.width + si(CELL_GAP)
        }

        slots.firstOrNull { it.role == Role.LEGAL_TOGGLE }?.widget?.let {
            it.setSize(si(LEGAL_SIZE), si(LEGAL_SIZE))
            it.setPosition(si(EDGE), screen.height - si(EDGE) - si(LEGAL_SIZE))
        }
        slots.firstOrNull { it.role == Role.LEGAL_LINK }?.let { slot ->
            val width = Render.textWidth(slot.label, sf(LEGAL_TEXT), Fonts.regular).toInt() + 1
            val height = Render.textHeight(sf(LEGAL_TEXT), Fonts.regular).toInt() + 1
            slot.widget.shown = legalOpen
            slot.widget.setSize(width, height)
            slot.widget.setPosition(si(EDGE) + si(LEGAL_SIZE) + si(EDGE), screen.height - si(EDGE) - si(LEGAL_SIZE) / 2 - height / 2)
        }
        ForeignWidgets.placeLinks(screen, slots.filter { it.role == Role.LINK })
        slots.filter { it.role == Role.HIDDEN }.forEach { it.widget.shown = false }
        layoutPopover(screen)
    }

    private fun layoutPopover(screen: TitleScreen) {
        val confirm = slots.filter { it.role == Role.CONFIRM }.sortedBy { it.order }.map { ConfirmCard.Choice(it.widget, it.label, it.danger) }
        val anchor = slots.firstOrNull { it.role == Role.ICON && it.order == ICON_QUIT }?.widget
        quitCard.layout(quitConfirmOpen, anchor, confirmQuestion(), confirm, screen.width, screen.height, scale)
    }

    internal fun confirmQuestion() = tr("confirm_quit", "Quit the game?")

    private fun itemWidth(slot: Slot): Float {
        val icon = if (slot.icon != null) sf(ITEM_ICON) + sf(ITEM_PAD) / 2 else 0f
        return sf(ITEM_PAD) * 2 + icon + Render.textWidth(slot.label, sf(ITEM_SIZE), Fonts.medium)
    }

    private fun draw(screen: TitleScreen) {
        if (options.title == Title.BLACKADDONS) drawTitle(screen)
        slots.forEach { slot ->
            val target = if (slot.widget.active && highlighted(slot.widget)) 1f else 0f
            val eased = hover.getOrPut(slot.widget) { DecayAnimation(0f) }.get(target)
            when (slot.role) {
                Role.TEXT -> drawText(slot, eased)
                Role.ICON -> drawIcon(slot, eased)
                Role.LINK -> drawLink(slot, eased)
                Role.LEGAL_TOGGLE -> drawLegalToggle(slot, eased)
                Role.LEGAL_LINK -> if (legalOpen) drawLegal(slot, eased)
                Role.FOREIGN_ICON, Role.BADGE, Role.CONFIRM, Role.HIDDEN -> Unit
            }
        }
        if (!quitCard.shown) slots.firstOrNull { it.role == Role.ICON && highlighted(it.widget) }?.let(::drawTooltip)
        hover.keys.retainAll(slots.map { it.widget }.toSet())
    }

    internal val CONTOUR = Color(8, 4, 14, 235)
    internal val SHADOW = Color(0, 0, 0, 120)
    internal val OUTLINE_OFFSETS = listOf(-1 to -1, 0 to -1, 1 to -1, -1 to 0, 1 to 0, -1 to 1, 0 to 1, 1 to 1)

}
