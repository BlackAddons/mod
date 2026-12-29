package org.blackaddons.api.event.render

import org.blackaddons.api.cosmetics.Cosmetic
import org.blackaddons.api.event.Event
import java.util.UUID

/** Fires before a player's name is shown, including yours. Change [cosmetic] to rename them. Runs a lot, keep the code light :) */
class PlayerNameEvent(
    val uuid: UUID,
    var cosmetic: Cosmetic?,
) : Event()
