package org.blackaddons.cheat.features.impl.cheats

import org.blackaddons.api.Platform
import org.blackaddons.api.event.ClientTickEvent
import org.blackaddons.api.event.EventPriority
import org.blackaddons.api.event.WorldChangeEvent
import org.blackaddons.api.event.network.PlayerPacketEvent
import org.blackaddons.api.feature.Categories
import org.blackaddons.api.feature.Feature
import org.blackaddons.api.player.Lease
import org.blackaddons.api.world.ItemInfo
import kotlin.math.roundToInt

/**
 * Freezes the player after a Bonzo's Staff click until the launch lands, so the server launches you from where you
 * clicked instead of wherever you walked to meanwhile.
 */
object BonzoFreeze : Feature(
    description = "Stops you in place after you use Bonzo's Staff until its launch lands, so every launch starts from the spot you clicked.",
    name = "Bonzo Freeze",
) {

    override val section = Categories.Cheats.Dungeons

    private val delay by number("Delay", default = 2.0, min = 0.0, max = 5.0, step = 1.0, unit = "ticks")
        .withDescription("Ticks you keep moving after the click before the freeze starts.")

    private val timeout by number("Timeout", default = 200.0, min = 100.0, max = 1500.0, step = 50.0, unit = "ms")
        .withDescription("Lets go if no launch arrives in this time. Raise it on high ping.")

    private val timer = BonzoFreezeTimer { Platform.movement.freeze(this) }

    override fun init() {
        register<ClientTickEvent.Pre>(EventPriority.HIGH) {
            timer.tick((timeout.value / 50).roundToInt(), Platform.player.isInGame)
        }
        register<PlayerPacketEvent.UseItemSent> {
            if (event.mainHand && Platform.player.isInGame) timer.onUse(isBonzoStaff(Platform.player.mainHandItem), delay.value.toInt())
        }
        register<PlayerPacketEvent.Knockback> { timer.onKnockback() }
        register<PlayerPacketEvent.TeleportAccepted> { timer.onTeleport() }
        register<WorldChangeEvent> { timer.reset() }
    }

    override fun onDisable() {
        super.onDisable()
        timer.reset()
    }
}

internal fun isBonzoStaff(item: ItemInfo?): Boolean =
    item != null && (item.skyblockId?.contains("BONZO_STAFF") == true || item.name.contains("bonzo's staff", ignoreCase = true))

/**
 * The freeze's timing. A click waits [onUse]'s delay, then freezes until the next launch (any knockback counts),
 * a teleport, the timeout or [MAX_TICKS]. A launch during the delay cancels it. Client thread only.
 */
internal class BonzoFreezeTimer(private val freeze: () -> Lease?) {
    private var lease: Lease? = null
    private var remaining = 0
    private var holding = false
    private var pending = 0
    private var seen = 0
    private var held = 0
    private var launches = 0

    val isFrozen: Boolean get() = lease?.isActive == true

    fun onUse(staff: Boolean, delayTicks: Int) {
        if (holding || pending > 0 || isFrozen || !staff) return
        seen = launches
        if (delayTicks > 0) pending = delayTicks else freezeNow()
    }

    fun onKnockback() {
        launches++
    }

    fun onTeleport() = unfreeze()

    /** At the start of every client tick; the hard cap counts down even with no player. */
    fun tick(timeoutTicks: Int, inGame: Boolean) {
        if (inGame) {
            when {
                pending > 0 -> if (launches != seen) pending = 0 else if (--pending == 0) freezeNow()
                holding -> when {
                    launches != seen -> letGo()
                    !isFrozen -> holding = false
                    ++held > timeoutTicks -> letGo()
                }
            }
        }
        if (isFrozen && --remaining <= 0) unfreeze()
    }

    fun reset() {
        pending = 0
        holding = false
        unfreeze()
    }

    private fun freezeNow() {
        if (!isFrozen) lease = freeze()
        remaining = MAX_TICKS
        holding = true
        held = 0
    }

    private fun letGo() {
        pending = 0
        if (holding) {
            holding = false
            unfreeze()
        }
    }

    private fun unfreeze() {
        lease?.release()
        lease = null
        remaining = 0
    }

    private companion object {
        const val MAX_TICKS = 36
    }
}
