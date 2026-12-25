package org.blackaddons.core.actions.handlers
import org.blackaddons.api.Platform
import org.blackaddons.api.event.ClientTickEvent
import org.blackaddons.api.event.EventBus
import org.blackaddons.api.event.input.KeyInputEvent
import org.blackaddons.api.event.input.MouseClickEvent
import org.blackaddons.api.event.render.RenderWorldEvent
import org.blackaddons.api.event.subscribe
import org.blackaddons.api.event.world.EntitySnapshot
import org.blackaddons.api.event.world.GuiEvent
import org.blackaddons.api.input.InputType
import org.blackaddons.api.util.Uuids
import org.blackaddons.api.world.Vec3d
import org.blackaddons.core.actions.ActionStorage
import org.blackaddons.core.actions.WaitMode
import org.blackaddons.core.actions.WaypointAction
import org.blackaddons.core.actions.WaypointDefinition
import org.blackaddons.core.actions.WaypointShape
import org.blackaddons.core.actions.execution.ActionRunner
import org.blackaddons.core.actions.steps.WaitStep
import org.blackaddons.core.render.WorldRenderPrefs
import java.awt.Color
import java.util.UUID
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sqrt
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

internal object WaypointActionHandler {
    private const val OTHERS_RANGE = 128.0

    private var playerInsideState = HashMap<Pair<UUID, String>, Boolean>()
    private var lastPos: Vec3d? = null
    private val lastTriggerTimes = mutableMapOf<Pair<UUID, String>, TimeSource.Monotonic.ValueTimeMark>()

    fun init() {
        EventBus.subscribe<ClientTickEvent.Post> { onTick() }
        EventBus.subscribe<RenderWorldEvent> { onRenderWorld() }
        EventBus.subscribe<GuiEvent.Close> { triggerStandingIn { it.triggerOnGuiExit } }
        EventBus.subscribe<KeyInputEvent> { if (event.isPress && !event.synthetic) onPress(InputType.KEYBOARD, event.key) }
        EventBus.subscribe<MouseClickEvent> { if (event.isPress) onPress(InputType.MOUSE, event.button) }
    }

    internal fun onTick() {
        if (!Platform.player.isInGame) {
            playerInsideState.clear()
            return
        }

        val px = Platform.player.x
        val py = Platform.player.y
        val pz = Platform.player.z
        val self = Platform.player.name.orEmpty()
        triggerPassed(self)
        val others = if (ActionStorage.waypoints.any { it.watchesOthers && isWaypointActive(it) }) otherPlayers(px, py, pz) else emptyList()

        val seen = HashMap<Pair<UUID, String>, Boolean>()
        for (wp in ActionStorage.waypoints) {
            val active = isWaypointActive(wp)
            track(wp, active, null, self, px, py, pz, seen)
            if (wp.watchesOthers) {
                for (other in others) track(wp, active, other.name, other.name, other.x, other.y, other.z, seen)
            }
        }
        playerInsideState = seen
    }

    private fun track(
        wp: WaypointDefinition,
        active: Boolean,
        player: String?,
        name: String,
        x: Double,
        y: Double,
        z: Double,
        seen: MutableMap<Pair<UUID, String>, Boolean>,
    ) {
        val key = wp.id to name
        if (!active) {
            seen[key] = false
            return
        }
        val inside = isInside(wp, x, y, z)
        seen[key] = inside
        val before = playerInsideState[key] ?: return
        if (before != inside) triggerActions(wp, player, name) { if (inside) it.triggerOnEntry else it.triggerOnExit }
    }

    private fun triggerPassed(name: String) {
        val from = Platform.player.moveStart
        val to = Platform.player.pos
        if (to == lastPos) return
        lastPos = to
        ActionStorage.waypoints
            .filter { isWaypointActive(it) && playerInsideState[it.id to name] == false && !isInside(it, to.x, to.y, to.z) }
            .mapNotNull { wp -> firstTouch(wp, from, to)?.let { wp to it } }
            .sortedBy { it.second }
            .forEach { (wp, _) -> triggerActions(wp, null, name) { it.triggerOnEntry || it.triggerOnExit } }
    }

    private fun firstTouch(wp: WaypointDefinition, from: Vec3d, to: Vec3d): Double? {
        var enter = 0.0
        var leave = 1.0
        fun clip(start: Double, delta: Double, min: Double, max: Double) {
            if (delta == 0.0) {
                if (start !in min..max) enter = Double.POSITIVE_INFINITY
                return
            }
            val toMin = (min - start) / delta
            val toMax = (max - start) / delta
            enter = maxOf(enter, minOf(toMin, toMax))
            leave = minOf(leave, maxOf(toMin, toMax))
        }

        val x = from.x - wp.x
        val z = from.z - wp.z
        val dx = to.x - from.x
        val dz = to.z - from.z
        val length = hypot(dx, dz)
        clip(from.y - wp.y, to.y - from.y, 0.0, wp.height)
        if (wp.shape == WaypointShape.BOX) {
            clip(x, dx, -wp.radius, wp.radius)
            clip(z, dz, -wp.halfZ, wp.halfZ)
        } else if (length == 0.0) {
            clip(hypot(x, z), 0.0, 0.0, wp.radius)
        } else {
            val aside = (x * dz - z * dx) / length
            if (abs(aside) > wp.radius) return null
            val halfChord = sqrt(wp.radius * wp.radius - aside * aside)
            clip((x * dx + z * dz) / length, length, -halfChord, halfChord)
        }
        return enter.takeIf { it <= leave }
    }

    private fun otherPlayers(x: Double, y: Double, z: Double): List<EntitySnapshot> {
        val self = Platform.player.uuid
        return Platform.world.entitiesNear(x, y, z, OTHERS_RANGE)
            .filter { it.isPlayer && it.uuid != self && Uuids.isAccount(it.uuid) }
    }

    internal fun onPress(type: InputType, code: Int) {
        if (!Platform.screenHost.anyScreenOpen) triggerStandingIn { it.triggerKey.matches(type, code) }
    }

    private fun triggerStandingIn(fires: (WaypointAction) -> Boolean) {
        if (!Platform.player.isInGame) return

        val px = Platform.player.x
        val py = Platform.player.y
        val pz = Platform.player.z
        val self = Platform.player.name.orEmpty()

        for (wp in ActionStorage.waypoints) {
            if (!isWaypointActive(wp)) continue
            if (isInside(wp, px, py, pz)) triggerActions(wp, null, self, fires)
        }
    }

    private fun isWaypointActive(wp: WaypointDefinition): Boolean {
        if (!wp.enabled) return false
        if (!ActionStorage.inActiveGroup(ActionStorage.waypointGroups, wp)) return false
        return true
    }

    private fun isInside(wp: WaypointDefinition, x: Double, y: Double, z: Double): Boolean {
        if (y < wp.y || y > wp.y + wp.height) return false
        val dx = x - wp.x
        val dz = z - wp.z
        return if (wp.shape == WaypointShape.BOX) {
            abs(dx) <= wp.radius && abs(dz) <= wp.halfZ
        } else {
            dx * dx + dz * dz <= wp.radius * wp.radius
        }
    }

    private fun triggerActions(wp: WaypointDefinition, player: String?, name: String, fires: (WaypointAction) -> Boolean) {
        val key = wp.id to name
        if (isOnCooldown(wp, key)) return

        var triggeredAny = false
        var queuedActions = false
        for (action in wp.actions) {
            if (!action.enabled || !action.triggeredBy.allows(player) || !fires(action)) continue
            triggeredAny = true

            if (ActionRunner.run(
                    steps = action.actions,
                    feedback = action,
                    waypoint = wp,
                    clearPrevious = !queuedActions,
                    defaultNotificationTitle = wp.name.ifBlank { "Waypoint Action" },
                    player = player,
                )) {
                queuedActions = true
            }
        }

        if (triggeredAny) {
            lastTriggerTimes[key] = TimeSource.Monotonic.markNow()
        }
    }

    private fun isOnCooldown(wp: WaypointDefinition, key: Pair<UUID, String>): Boolean {
        if (wp.reuseCooldownSeconds <= 0f) return false
        val last = lastTriggerTimes[key] ?: return false
        return last.elapsedNow() < wp.reuseCooldownSeconds.toDouble().seconds
    }

    private fun onRenderWorld() {
        if (!Platform.player.isInGame) return

        val renderer = Platform.worldRenderer
        val throughBlocks = !WorldRenderPrefs.waypointDepthCheck()
        val depthPriority = !throughBlocks

        for (wp in ActionStorage.waypoints) {
            if (!isWaypointActive(wp)) continue

            val rawColor = wp.colorRgb
            val color = if ((rawColor and 0xFF000000.toInt()) == 0) Color(rawColor or 0xFF000000.toInt(), true) else Color(rawColor, true)

            if (wp.showBeacon && renderer.isVisible(wp.x - 0.5, -64.0, wp.z - 0.5, wp.x + 0.5, 320.0, wp.z + 0.5)) {
                renderer.beacon(wp.x, wp.z, color, throughBlocks = throughBlocks)
            }

            val x1 = wp.x - wp.radius
            val y1 = wp.y
            val z1 = wp.z - wp.halfZ
            val x2 = wp.x + wp.radius
            val y2 = wp.y + wp.height
            val z2 = wp.z + wp.halfZ
            val shapeVisible = renderer.isVisible(x1, y1, z1, x2, y2, z2)

            if (wp.showFullShape && shapeVisible) {
                val alpha = if (color.alpha == 255) 80 else color.alpha
                val filledColor = Color(color.red, color.green, color.blue, alpha)
                if (wp.shape == WaypointShape.BOX) {
                    renderer.filledBox(x1, y1, z1, x2, y2, z2, filledColor, throughBlocks, depthPriority)
                } else {
                    renderer.filledCylinder(wp.x, y1, wp.z, y2, wp.radius, filledColor, throughBlocks, depthPriority)
                }
            }

            if (wp.showShape && shapeVisible) {
                if (wp.shape == WaypointShape.BOX) {
                    renderer.boxEdges(x1, y1, z1, x2, y2, z2, color, 2f, throughBlocks, depthPriority)
                } else {
                    renderer.ring(wp.x, wp.y, wp.z, wp.radius, color, 2f, throughBlocks, depthPriority)
                    if (wp.showFullShape && wp.height > 0) {
                        renderer.ring(wp.x, y2, wp.z, wp.radius, color, 2f, throughBlocks, depthPriority)
                    }
                }
            }

            if (wp.showText && wp.name.isNotBlank()) {
                renderer.text(wp.name, wp.x, wp.y + wp.height + 0.5, wp.z, color, 1.2f, throughBlocks)
            }

            var hasWaitSteps = false
            for (action in wp.actions) {
                if (!action.enabled) continue
                for (step in action.actions) {
                    if (step.enabled && step.paramsOf(WaitStep)?.waitMode == WaitMode.POSITION) {
                        hasWaitSteps = true
                        break
                    }
                }
                if (hasWaitSteps) break
            }

            if (hasWaitSteps) {
                var lastX = wp.x
                var lastY = wp.y + 0.5
                var lastZ = wp.z

                for (action in wp.actions) {
                    if (!action.enabled) continue
                    for (entry in action.actions) {
                        val step = entry.paramsOf(WaitStep)?.takeIf { entry.enabled && it.waitMode == WaitMode.POSITION } ?: continue

                        val stepX = if (step.useCoordinates) step.targetX else wp.x
                        val stepY = if (step.useCoordinates) step.targetY else wp.y
                        val stepZ = if (step.useCoordinates) step.targetZ else wp.z
                        val stepRadius = if (step.waitRadius > 0.0) step.waitRadius else 1.0

                        val stepVisible = renderer.isVisible(
                            minOf(lastX, stepX - stepRadius), minOf(lastY, stepY), minOf(lastZ, stepZ - stepRadius),
                            maxOf(lastX, stepX + stepRadius), maxOf(lastY, stepY + 0.5), maxOf(lastZ, stepZ + stepRadius),
                        )
                        if (stepVisible) {
                            renderer.line(lastX, lastY, lastZ, stepX, stepY + 0.5, stepZ, color, 2.5f, throughBlocks, depthPriority)

                            renderer.ring(stepX, stepY, stepZ, stepRadius, color, 2f, throughBlocks, depthPriority)
                        }

                        lastX = stepX
                        lastY = stepY + 0.5
                        lastZ = stepZ
                    }
                }
            }
        }
    }
}
