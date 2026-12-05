package org.blackaddons.core.ui.screen.actions.modals

import org.blackaddons.api.Platform
import org.blackaddons.api.event.EventBus
import org.blackaddons.api.event.EventPriority
import org.blackaddons.api.event.WorldChangeEvent
import org.blackaddons.api.event.input.KeyInputEvent
import org.blackaddons.api.event.input.MouseClickEvent
import org.blackaddons.api.event.render.RenderHudEvent
import org.blackaddons.api.event.render.RenderWorldEvent
import org.blackaddons.api.event.subscribe
import org.blackaddons.api.input.Keys
import org.blackaddons.api.player.RaycastHit
import org.blackaddons.api.ui.UiScaling
import org.blackaddons.api.ui.render.Render
import org.blackaddons.api.ui.screen.UiManager
import org.blackaddons.api.ui.theme.TextStyle
import org.blackaddons.api.world.BlockPos3
import org.blackaddons.core.render.drawBlockSelection
import org.blackaddons.core.ui.modeIndicator
import org.blackaddons.core.ui.screen.actions.actionTr

/** Picks a box waypoint's corners in the world: the UI steps aside for two left-clicks, then comes back as it was. */
internal object WaypointCornerPicker {
    private const val REACH = 64.0
    private const val INDICATOR_OFFSET_Y = 35f

    private var onPicked: ((BlockPos3, BlockPos3) -> Unit)? = null
    private var first: BlockPos3? = null

    fun init() {
        EventBus.subscribe<MouseClickEvent>(EventPriority.HIGHEST) {
            if (onPicked == null || !event.isPress || Platform.screenHost.anyScreenOpen) return@subscribe
            when (event.button) {
                Keys.MOUSE_LEFT -> target()?.let(::pick)
                Keys.MOUSE_RIGHT -> finish()
                else -> return@subscribe
            }
            event.cancelled = true
        }
        EventBus.subscribe<KeyInputEvent>(EventPriority.HIGHEST) {
            if (onPicked == null || !event.isPress || event.key != Keys.ESCAPE || Platform.screenHost.anyScreenOpen) return@subscribe
            event.cancelled = true
            finish()
        }
        EventBus.subscribe<RenderWorldEvent> {
            if (onPicked == null) return@subscribe
            val target = target()
            drawBlockSelection(first ?: target, target.takeIf { first != null })
        }
        EventBus.subscribe<RenderHudEvent> { if (onPicked != null) drawIndicator() }
        EventBus.subscribe<WorldChangeEvent> {
            if (onPicked == null) return@subscribe
            onPicked = null
            first = null
            UiManager.closeSuspended()
        }
    }

    /** Hides the UI until both corners are picked or the player cancels. [onPicked] runs before it shows again. */
    fun start(onPicked: (BlockPos3, BlockPos3) -> Unit) {
        this.onPicked = onPicked
        first = null
        UiManager.suspend()
    }

    private fun pick(pos: BlockPos3) {
        val corner = first
        if (corner == null) {
            first = pos
            return
        }
        onPicked?.invoke(corner, pos)
        finish()
    }

    private fun finish() {
        onPicked = null
        first = null
        UiManager.resume()
    }

    /** The space in front of the clicked face, where a placed block would go, so clicking the floor picks where you stand. */
    private fun target(): BlockPos3? {
        val hit = Platform.raycast.lookingAtCamera(REACH, includeEntities = false) as? RaycastHit.Block ?: return null
        return BlockPos3(hit.pos.x + hit.face.offsetX, hit.pos.y + hit.face.offsetY, hit.pos.z + hit.face.offsetZ)
    }

    /* Where FME's Edit Mode card sits by default: centered, a little under the crosshair. */
    private fun drawIndicator() {
        val card = modeIndicator {
            text(actionTr("waypoint.pick_corner", "Waypoint corner %d: left-click a block", if (first == null) 1 else 2), TextStyle.SMALL_PRIMARY_MEDIUM)
            text(actionTr("waypoint.pick_cancel", "Esc or right-click: cancel"), TextStyle.SMALL_MUTED)
        }
        val factor = UiScaling.hudFactor
        Render.push()
        Render.scale(factor, factor)
        card.draw(
            (Platform.window.scaledWidth / factor - card.width) / 2,
            (Platform.window.scaledHeight / factor - card.height) / 2 + INDICATOR_OFFSET_Y,
        )
        Render.pop()
    }
}
