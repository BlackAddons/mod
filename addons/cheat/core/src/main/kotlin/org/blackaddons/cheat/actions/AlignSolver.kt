package org.blackaddons.cheat.actions

import org.blackaddons.api.player.MoveKey
import org.blackaddons.api.world.Vec3d
import org.blackaddons.api.world.ViewAngles
import kotlin.math.IEEErem
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.roundToLong
import kotlin.math.sin

/**
 * ALIGN math: the one or two input ticks that land on the target. It's pure, so it runs in tests without Minecraft.
 * The sine table, drag and mouse grid have to match vanilla bit for bit.
 */
internal object AlignSolver {

    /** Below this squared speed vanilla just zeroes X/Z velocity (LivingEntity.aiStep). */
    const val MIN_MOVEMENT_DISTANCE_SQR = 9.0E-6

    private const val SIN_TABLE_SIZE = 65536
    private const val SIN_MASK = 65535
    private const val COS_OFFSET = 16384
    private const val SIN_SCALE = 10430.378350470453
    private const val DEG_TO_RAD_F = 0.017453292f

    // Without a mouse grid, the finest yaw step that still changes the push.
    private const val TABLE_STEP_DEGREES = 360f / SIN_TABLE_SIZE
    // Yaw steps tried around the closed-form yaws.
    private const val SEARCH_RADIUS = 4
    // Re-aims that fold the drift the cutoff truncates back into the closed form.
    private const val CUTOFF_PASSES = 4

    private val SIN_TABLE = FloatArray(SIN_TABLE_SIZE) { i ->
        sin(i.toDouble() / SIN_SCALE).toFloat()
    }

    private val KEY_TURNS = listOf(
        MoveKey.FORWARD to 0f,
        MoveKey.LEFT to 90f,
        MoveKey.RIGHT to -90f,
        MoveKey.BACKWARD to 180f,
    )

    /**
     * Yaws the game can send: [from] plus whole [step]s (the mouse grid), any yaw when [step] is 0. [turnKeys] lets a
     * strafe or back key carry the move so the look turns less.
     */
    data class YawGrid(val from: Float, val step: Float, val turnKeys: Boolean)

    /** One input tick as the game runs it: the look yaw sent and the key held. */
    data class Heading(val lookYaw: Float, val key: MoveKey)

    data class SnapSolution(val first: Heading, val second: Heading?, val error: Double)

    private class Body(var x: Double, var z: Double, var vx: Double, var vz: Double) {
        fun tick(push: Heading?, acceleration: Double, friction: Double) {
            if (vx * vx + vz * vz < MIN_MOVEMENT_DISTANCE_SQR) {
                vx = 0.0
                vz = 0.0
            }
            if (push != null) {
                val (ux, uz) = unit(push)
                vx += acceleration * ux
                vz += acceleration * uz
            }
            x += vx
            z += vz
            vx *= friction
            vz *= friction
        }

        fun rest(friction: Double) {
            while (vx * vx + vz * vz >= MIN_MOVEMENT_DISTANCE_SQR) tick(null, 0.0, friction)
        }

        fun copy() = Body(x, z, vx, vz)
    }

    fun predictedPath(
        sx: Double, sz: Double, sy: Double,
        vx: Double, vz: Double,
        aWalk: Double, f: Double,
        first: Heading, second: Heading?,
    ): ArrayList<Vec3d> {
        val body = Body(sx, sz, vx, vz)
        val list = arrayListOf(Vec3d(sx, sy, sz))
        for (push in listOfNotNull(first, second)) {
            body.tick(push, aWalk, f)
            list.add(Vec3d(body.x, sy, body.z))
        }
        body.rest(f)
        list.add(Vec3d(body.x, sy, body.z))
        return list
    }

    fun solveSnap(
        sx: Double, sz: Double, vx: Double, vz: Double,
        tx: Double, tz: Double, aWalk: Double, f: Double,
        grid: YawGrid,
    ): SnapSolution {
        val start = Body(sx, sz, vx, vz)
        val pair = listOf(1, -1).map { solvePair(start, tx, tz, aWalk, f, grid, it) }.minBy { it.error }
        val single = solveSingle(start, tx, tz, aWalk, f, grid)
        return if (single.error < pair.error) single else pair
    }

    fun correctSecondYaw(
        realX: Double, realZ: Double,
        realVx: Double, realVz: Double,
        targetX: Double, targetZ: Double,
        aWalk: Double, f: Double,
        planned: Heading, grid: YawGrid,
    ): Heading {
        val start = Body(realX, realZ, realVx, realVz)
        val corrected = solveSingle(start, targetX, targetZ, aWalk, f, grid)
        val plannedError = error(start, aWalk, f, planned, null, targetX, targetZ)
        return if (corrected.error < plannedError) corrected.first else planned
    }

    /** The look and key that move along [moveYaw], with the look on [grid]. */
    fun heading(moveYaw: Float, grid: YawGrid): Heading {
        val keys = if (grid.turnKeys) KEY_TURNS else KEY_TURNS.subList(0, 1)
        val (key, turn) = keys.minBy { (_, turn) -> abs(ViewAngles.yawDelta(grid.from, moveYaw + turn)) }
        return Heading(onGrid(ViewAngles.unwrap(moveYaw + turn, near = grid.from), grid), key)
    }

    private fun solveSingle(start: Body, tx: Double, tz: Double, aWalk: Double, f: Double, grid: YawGrid): SnapSolution {
        var seed = heading(0f, grid)
        var aimX = tx
        var aimZ = tz
        repeat(CUTOFF_PASSES) {
            val (rx, rz) = owed(start, aimX, aimZ, aWalk, f)
            seed = heading(yawOf(rx, rz), grid)
            val (lx, lz) = landing(start, aWalk, f, seed, null)
            aimX += tx - lx
            aimZ += tz - lz
        }

        var best = SnapSolution(seed, null, Double.MAX_VALUE)
        for (i in -SEARCH_RADIUS..SEARCH_RADIUS) {
            val push = shifted(seed, i, grid)
            val err = error(start, aWalk, f, push, null, tx, tz)
            if (err < best.error) best = SnapSolution(push, null, err)
        }
        return best
    }

    // Two unit pushes summing to the owed impulse R sit at angle(R) +- acos(|R| / 2); sign picks the mirror.
    private fun solvePair(
        start: Body, tx: Double, tz: Double, aWalk: Double, f: Double, grid: YawGrid, sign: Int,
    ): SnapSolution {
        var first = heading(0f, grid)
        var second = first
        var aimX = tx
        var aimZ = tz
        repeat(CUTOFF_PASSES) {
            val (rx, rz) = owed(start, aimX, aimZ, aWalk, f)
            val toward = yawOf(rx, rz)
            val spread = sign * Math.toDegrees(acos((hypot(rx, rz) / 2.0).coerceAtMost(1.0))).toFloat()
            first = heading(toward + spread, grid)
            second = heading(toward - spread, grid.copy(from = first.lookYaw))
            val (lx, lz) = landing(start, aWalk, f, first, second)
            aimX += tx - lx
            aimZ += tz - lz
        }

        var best = SnapSolution(first, second, Double.MAX_VALUE)
        for (i in -SEARCH_RADIUS..SEARCH_RADIUS) {
            val push1 = shifted(first, i, grid)
            // The second look snaps from wherever the first one landed.
            val secondGrid = grid.copy(from = push1.lookYaw)
            for (j in -SEARCH_RADIUS..SEARCH_RADIUS) {
                val push2 = shifted(second, j, secondGrid)
                val err = error(start, aWalk, f, push1, push2, tx, tz)
                if (err < best.error) best = SnapSolution(push1, push2, err)
            }
        }
        return best
    }

    // Owed impulse in pushes: landing = position + (velocity + aWalk * sum(units)) / (1 - f), cutoff aside.
    private fun owed(body: Body, aimX: Double, aimZ: Double, aWalk: Double, f: Double): Pair<Double, Double> {
        val moving = body.vx * body.vx + body.vz * body.vz >= MIN_MOVEMENT_DISTANCE_SQR
        val vx = if (moving) body.vx else 0.0
        val vz = if (moving) body.vz else 0.0
        return ((aimX - body.x) * (1.0 - f) - vx) / aWalk to ((aimZ - body.z) * (1.0 - f) - vz) / aWalk
    }

    private fun landing(start: Body, aWalk: Double, f: Double, first: Heading, second: Heading?): Pair<Double, Double> {
        val body = start.copy()
        body.tick(first, aWalk, f)
        if (second != null) body.tick(second, aWalk, f)
        body.rest(f)
        return body.x to body.z
    }

    private fun error(
        start: Body, aWalk: Double, f: Double, first: Heading, second: Heading?, tx: Double, tz: Double,
    ): Double {
        val (x, z) = landing(start, aWalk, f, first, second)
        return hypot(x - tx, z - tz)
    }

    private fun shifted(heading: Heading, steps: Int, grid: YawGrid): Heading {
        val step = if (grid.step > 0f) grid.step else TABLE_STEP_DEGREES
        return Heading(onGrid(heading.lookYaw + steps * step, grid), heading.key)
    }

    // shortcut: counts * step can sit one float ulp off MouseGrid's counts * sens * 0.15, far below a table step; pass the raw sens if that ever flips an index that matters.
    private fun onGrid(yaw: Float, grid: YawGrid): Float {
        if (grid.step <= 0f) return yaw
        return grid.from + ((yaw - grid.from) / grid.step).roundToLong() * grid.step
    }

    // Forward push along yaw is (-sin, cos).
    private fun yawOf(x: Double, z: Double): Float = Math.toDegrees(atan2(-x, z)).toFloat()

    // Vanilla getInputVector for the key's (strafe, forward) input.
    private fun unit(heading: Heading): Pair<Double, Double> {
        val sin = sinOf(heading.lookYaw)
        val cos = cosOf(heading.lookYaw)
        return when (heading.key) {
            MoveKey.LEFT -> cos to sin
            MoveKey.RIGHT -> -cos to -sin
            MoveKey.BACKWARD -> sin to -cos
            else -> -sin to cos
        }
    }

    private fun sinOf(yaw: Float): Double {
        val radians = (yaw * DEG_TO_RAD_F).toDouble()
        val idx = (radians * SIN_SCALE).toLong() and SIN_MASK.toLong()
        return SIN_TABLE[idx.toInt()].toDouble()
    }

    private fun cosOf(yaw: Float): Double {
        val radians = (yaw * DEG_TO_RAD_F).toDouble()
        val idx = (radians * SIN_SCALE + COS_OFFSET).toLong() and SIN_MASK.toLong()
        return SIN_TABLE[idx.toInt()].toDouble()
    }

    fun driftOf(velocity: Double, friction: Double): Double {
        var drift = 0.0
        var curVx = velocity
        while (curVx * curVx >= MIN_MOVEMENT_DISTANCE_SQR) {
            drift += curVx
            curVx *= friction
        }
        return drift
    }

    fun driftVector(vx: Double, vz: Double, friction: Double): Pair<Double, Double> {
        var curVx = vx
        var curVz = vz
        var driftX = 0.0
        var driftZ = 0.0
        while (curVx * curVx + curVz * curVz >= MIN_MOVEMENT_DISTANCE_SQR) {
            driftX += curVx
            driftZ += curVz
            curVx *= friction
            curVz *= friction
        }
        return Pair(driftX, driftZ)
    }

    fun modifiedFriction(friction: Float, modifier: Float): Float =
        (1f - (1f - friction) * modifier).coerceIn(0f, 1f)

    fun wrapDegrees(degrees: Double): Double = degrees.IEEErem(360.0)
}
