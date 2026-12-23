package org.blackaddons.platform.impl.gui

import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.network.chat.Component
import org.blackaddons.api.ui.icon.LucideIcons
import org.blackaddons.api.ui.icon.VectorIcon
import org.blackaddons.api.util.I18n
import org.blackaddons.platform.impl.gui.TitleMenu.Own
import org.blackaddons.platform.impl.gui.TitleMenu.Role

/**
 * What [ForeignWidgets] can't tell about Essential: translated names and icons, and which widgets are badges or
 * duplicates. Essential draws its buttons itself, over stand-in widgets labeled "<essential_wardrobe>" and so on. Once a
 * stand-in's text changes, Essential stops drawing that button and lets the stand-in run its action.
 */
internal object EssentialButtons {

    private const val PREFIX = "<essential_"

    private const val HOST = TitleMenu.TEXT_FOREIGN + 1
    private const val SOCIAL = TitleMenu.TEXT_FOREIGN + 2
    private const val WARDROBE = TitleMenu.TEXT_FOREIGN + 3
    private const val PICTURES = TitleMenu.TEXT_FOREIGN + 4
    private const val SETTINGS = TitleMenu.TEXT_FOREIGN + 5
    private const val ACCOUNT = TitleMenu.TEXT_FOREIGN + 6

    private val tr = I18n.scope("blackaddons.main_menu.essential")

    fun adopt(widget: AbstractWidget): Own? {
        val label = widget.message.string
        if (!label.startsWith(PREFIX)) return null
        return when (label.removeSurrounding(PREFIX, ">")) {
            "invite_host" -> entry(widget, tr("host", "Host"), LucideIcons.userPlus, HOST)
            "social" -> entry(widget, tr("social", "Social"), LucideIcons.messages, SOCIAL)
            "wardrobe_2" -> entry(widget, tr("wardrobe", "Wardrobe"), LucideIcons.cosmeticEditor, WARDROBE)
            "pictures" -> entry(widget, tr("pictures", "Pictures"), LucideIcons.image, PICTURES)
            "settings" -> entry(widget, tr("settings", "Essential Settings"), LucideIcons.configs, SETTINGS)
            "account" -> entry(widget, tr("account", "Account"), LucideIcons.userRoundCog, ACCOUNT)
            "wardrobe", "player" -> Own(null, TitleMenu.TEXT_FOREIGN, Role.HIDDEN)
            "message" -> Own(null, SOCIAL, Role.BADGE)
            "beta", "update" -> Own(null, SETTINGS, Role.BADGE)
            else -> null
        }
    }

    private fun entry(widget: AbstractWidget, label: String, icon: VectorIcon, order: Int): Own {
        widget.message = Component.literal(label)
        return Own(icon, order, Role.TEXT)
    }
}
