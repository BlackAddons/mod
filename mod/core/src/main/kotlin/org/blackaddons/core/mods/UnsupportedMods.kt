package org.blackaddons.core.mods

import org.blackaddons.api.Platform
import org.blackaddons.api.chat.ChatMessage
import org.blackaddons.api.event.EventListener
import org.blackaddons.api.event.EventPriority
import org.blackaddons.api.event.WorldChangeEvent
import org.blackaddons.api.ui.toast.ToastKind
import org.blackaddons.api.ui.toast.Toasts
import org.blackaddons.api.util.I18n
import org.blackaddons.core.chat.Brand
import org.blackaddons.core.chat.brand

object UnsupportedMods {

    private val IDS = setOf("adm", "engineerclient")

    private const val ANNOUNCE_DELAY_TICKS = 60

    private var announced = false

    fun start() {
        if (Platform.mods.loaded.none { it.id in IDS }) return
        EventListener(WorldChangeEvent::class.java, EventPriority.NORMAL) {
            if (!announced) Platform.scheduler.schedule(ANNOUNCE_DELAY_TICKS, ::announce)
        }.register()
    }

    private fun announce() {
        if (announced || !Platform.player.isInGame) return
        announced = true
        Toasts.show(I18n.tr("blackaddons.unsupported_mod.toast"), kind = ToastKind.ERROR)
        Platform.chat.local(ChatMessage.build {
            brand()
            append(I18n.tr("blackaddons.unsupported_mod.message"), Brand.FAIL)
        })
    }
}
