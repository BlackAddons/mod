package org.blackaddons.cheat.actions

import org.blackaddons.api.Platform
import org.blackaddons.api.player.MoveKey
import org.blackaddons.api.world.ViewAngles
import kotlin.math.hypot
import kotlin.time.Duration
import kotlin.time.TimeSource

internal object WalkEngine {
    private val KEY_DIRECTIONS = listOf(
        setOf(MoveKey.FORWARD) to 0f,
        setOf(MoveKey.FORWARD, MoveKey.RIGHT) to 45f,
        setOf(MoveKey.RIGHT) to 90f,
        setOf(MoveKey.BACKWARD, MoveKey.RIGHT) to 135f,
        setOf(MoveKey.BACKWARD) to 180f,
        setOf(MoveKey.BACKWARD, MoveKey.LEFT) to -135f,
        setOf(MoveKey.LEFT) to -90f,
        setOf(MoveKey.FORWARD, MoveKey.LEFT) to -45f,
    )

    var active: Boolean = false
        private set

    var keys: Set<MoveKey> = emptySet()
        private set

    private var targetX = 0.0
    private var targetZ = 0.0
    private var arrivalRadius = 0.0
    private var timeout = Duration.ZERO
    private var startedAt = TimeSource.Monotonic.markNow()

    fun start(x: Double, z: Double, arrivalRadius: Double, timeout: Duration) {
        targetX = x
        targetZ = z
        this.arrivalRadius = arrivalRadius
        this.timeout = timeout
        startedAt = TimeSource.Monotonic.markNow()
        active = true
        tick()
    }

    fun cancel() {
        active = false
        keys = emptySet()
    }

    fun tick() {
        if (!active) return
        val player = Platform.player
        val movement = Platform.movement
        if (!player.isInGame || movement.isScreenOpen || movement.isPassenger || movement.isFallFlying || startedAt.elapsedNow() > timeout) {
            cancel()
            return
        }

        val (push, drag) = AlignEngine.movementModel()
        val vx = movement.velocityX
        val vz = movement.velocityZ
        val (best, miss) = KEY_DIRECTIONS.map { (keys, turn) ->
            val direction = ViewAngles.direction(movement.serverYaw + turn, 0f)
            keys to missAfter(vx + push * direction.x, vz + push * direction.z, drag)
        }.minBy { it.second }

        if (miss < missAfter(vx, vz, drag)) {
            keys = best
            return
        }
        keys = emptySet()
        val left = hypot(targetX - player.x, targetZ - player.z)
        val stopped = vx * vx + vz * vz < AlignSolver.MIN_MOVEMENT_DISTANCE_SQR
        if (player.onGround && (stopped || left <= arrivalRadius)) cancel()
    }

    private fun missAfter(vx: Double, vz: Double, drag: Double): Double {
        val (driftX, driftZ) = AlignSolver.driftVector(vx, vz, drag)
        return hypot(targetX - Platform.player.x - driftX, targetZ - Platform.player.z - driftZ)
    }
}
