package org.blackaddons.cheat.actions

import org.blackaddons.api.Platform
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

object StopEngine {
    private const val MAX_RUN_TICKS = 10

    var active: Boolean = false
        private set

    var forcedForward: Boolean = false
        private set
    var forcedBackward: Boolean = false
        private set
    var forcedLeft: Boolean = false
        private set
    var forcedRight: Boolean = false
        private set

    private var runTicks: Int = 0
    private var lockTicks: Int = 0

    val shouldBlockMovementInput: Boolean
        get() = active || lockTicks > 0

    fun start() {
        active = true
        clearForcedInputs()
        runTicks = 0
    }

    fun cancel() {
        active = false
        clearForcedInputs()
        runTicks = 0
        lockTicks = 0
    }

    fun tick() {
        if (lockTicks > 0) lockTicks--
        if (!active) return

        val player = Platform.player
        val movementHost = Platform.movement

        if (!player.isInGame || movementHost.isScreenOpen || movementHost.isPassenger ||
            movementHost.isFallFlying || movementHost.isClimbing || movementHost.isInFluid
        ) {
            cancel()
            return
        }

        runTicks++
        if (runTicks > MAX_RUN_TICKS) {
            finish()
            return
        }

        val vx = movementHost.velocityX
        val vz = movementHost.velocityZ

        if (movementHost.isSprinting) {
            movementHost.stopSprinting()
        }

        val yawRad = Math.toRadians(movementHost.serverYaw.toDouble())
        val fwdX = -sin(yawRad)
        val fwdZ = cos(yawRad)
        val leftX = cos(yawRad)
        val leftZ = sin(yawRad)

        val fwdDot = vx * fwdX + vz * fwdZ
        val leftDot = vx * leftX + vz * leftZ

        val (push, _) = AlignEngine.movementModel()
        val pressFwd = abs(fwdDot + push) < abs(fwdDot)
        val pressBack = abs(fwdDot - push) < abs(fwdDot)
        val pressLeft = abs(leftDot + push) < abs(leftDot)
        val pressRight = abs(leftDot - push) < abs(leftDot)

        if (!pressFwd && !pressBack && !pressLeft && !pressRight) {
            finish()
            return
        }

        forcedForward = pressFwd
        forcedBackward = pressBack
        forcedLeft = pressLeft
        forcedRight = pressRight
    }

    private fun finish() {
        active = false
        clearForcedInputs()
        runTicks = 0
        lockTicks = 1
    }

    private fun clearForcedInputs() {
        forcedForward = false
        forcedBackward = false
        forcedLeft = false
        forcedRight = false
    }
}
