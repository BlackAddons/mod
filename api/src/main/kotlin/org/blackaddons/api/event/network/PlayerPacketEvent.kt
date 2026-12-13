package org.blackaddons.api.event.network

import org.blackaddons.api.event.Event

/** The local player's own traffic, posted on the client thread. */
sealed class PlayerPacketEvent : Event() {
    /** A use-item packet went out (an item used in the air, not a block or entity click). */
    class UseItemSent(val mainHand: Boolean) : PlayerPacketEvent()

    /** The client confirmed a server teleport. */
    data object TeleportAccepted : PlayerPacketEvent()

    /** The server set the player's velocity, or an explosion pushed it. Posted once it is applied. */
    data object Knockback : PlayerPacketEvent()
}
