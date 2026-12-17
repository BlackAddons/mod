package org.blackaddons.api.event.input

import org.blackaddons.api.event.Event
import org.blackaddons.api.player.MouseButton

/** Posted on the client thread whenever [org.blackaddons.api.player.InteractionHost] performs a synthetic click. */
class SyntheticClickEvent(val button: MouseButton) : Event()
