package org.blackaddons.api.ui.screen

import org.blackaddons.api.Platform
import org.blackaddons.api.event.EventBus
import org.blackaddons.api.event.EventPriority
import org.blackaddons.api.event.WorldChangeEvent
import org.blackaddons.api.event.input.KeyInputEvent
import org.blackaddons.api.event.input.MouseClickEvent
import org.blackaddons.api.event.render.RenderHudEvent
import org.blackaddons.api.event.render.RenderWorldEvent
import org.blackaddons.api.event.subscribe
import org.blackaddons.api.event.world.EntitySnapshot
import org.blackaddons.api.input.Keys
import org.blackaddons.api.player.BlockFace
import org.blackaddons.api.player.RaycastHit
import org.blackaddons.api.ui.UiScaling
import org.blackaddons.api.ui.layout.background
import org.blackaddons.api.ui.layout.bordered
import org.blackaddons.api.ui.layout.column
import org.blackaddons.api.ui.layout.padded
import org.blackaddons.api.ui.render.Render
import org.blackaddons.api.ui.theme.TextStyle
import org.blackaddons.api.ui.theme.Theme
import org.blackaddons.api.ui.theme.Theme.withAlpha
import org.blackaddons.api.util.I18n
import org.blackaddons.api.util.stripFormatting
import org.blackaddons.api.world.BlockPos3
import org.blackaddons.api.world.Box3d
import org.blackaddons.api.world.Vec3d

/**
 * Suspends the open UI so the player can aim at an entity or block in the live 3D world,
 * left-click to pick it (or right-click / Esc to cancel), and automatically resumes the UI.
 */
object WorldPicker {
    private const val DEFAULT_REACH = 64.0
    private const val INDICATOR_OFFSET_Y = 35f
    private const val LINE_GAP = 2f
    private const val PAD_X = 8f
    private const val PAD_Y = 6f
    private const val CARD_ALPHA = 220

    private sealed interface Session {
        val reach: Double
        val prompt: String

        class Entity(
            override val reach: Double,
            override val prompt: String,
            val labelOf: (EntitySnapshot) -> String,
            val onPicked: (EntitySnapshot) -> Unit,
        ) : Session

        class Block(
            override val reach: Double,
            override val prompt: String,
            val onPicked: (BlockPos3, BlockFace) -> Unit,
        ) : Session
    }

    @Volatile
    private var initialized = false

    @Volatile
    private var session: Session? = null

    /** True while waiting for the player to aim and click in the world. */
    val isActive: Boolean get() = session != null

    private val isAiming: Boolean get() = session != null && !Platform.screenHost.anyScreenOpen

    /** Suspends the current UI until the player left-clicks an entity (or cancels with Esc / right-click). */
    fun entity(
        reach: Double = DEFAULT_REACH,
        prompt: String = I18n.trOr("blackaddons.picker.entity", "Left-click an entity"),
        labelOf: (EntitySnapshot) -> String = { it.name.stripFormatting().trim().ifEmpty { it.typeId.substringAfter(':') } },
        onPicked: (EntitySnapshot) -> Unit,
    ) = start(Session.Entity(reach, prompt, labelOf, onPicked))

    /** Suspends the current UI until the player left-clicks a block (or cancels with Esc / right-click). */
    fun block(
        reach: Double = DEFAULT_REACH,
        prompt: String = I18n.trOr("blackaddons.picker.block", "Left-click a block"),
        onPicked: (BlockPos3, BlockFace) -> Unit,
    ) = start(Session.Block(reach, prompt, onPicked))

    /** Cancels an active pick and restores the suspended UI. */
    fun cancel() {
        if (session == null) return
        session = null
        UiManager.resume()
    }

    private fun start(next: Session) {
        ensureInit()
        session = next
        UiManager.suspend()
    }

    private fun ensureInit() {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            initialized = true
            EventBus.subscribe<MouseClickEvent>(EventPriority.HIGHEST) {
                val active = session
                if (active == null || !isAiming || !event.isPress) return@subscribe
                when (event.button) {
                    Keys.MOUSE_LEFT -> {
                        val hit = raycast(active) ?: return@subscribe
                        event.cancelled = true
                        complete(active, hit)
                    }
                    Keys.MOUSE_RIGHT -> {
                        event.cancelled = true
                        cancel()
                    }
                }
            }
            EventBus.subscribe<KeyInputEvent>(EventPriority.HIGHEST) {
                if (!isAiming || !event.isPress || event.key != Keys.ESCAPE) return@subscribe
                event.cancelled = true
                cancel()
            }
            EventBus.subscribe<RenderWorldEvent> {
                val active = session
                if (active == null || !isAiming) return@subscribe
                val box = highlightBox(active, event.tickDelta) ?: return@subscribe
                Platform.worldRenderer.boxEdges(
                    box.min.x, box.min.y, box.min.z,
                    box.max.x, box.max.y, box.max.z,
                    Theme.ACCENT,
                    thickness = 2.5f,
                    throughBlocks = false,
                )
            }
            EventBus.subscribe<RenderHudEvent> {
                val active = session
                if (active != null && isAiming) drawIndicator(active)
            }
            EventBus.subscribe<WorldChangeEvent> {
                if (session == null) return@subscribe
                session = null
                UiManager.closeSuspended()
            }
        }
    }

    private fun complete(active: Session, hit: RaycastHit) {
        session = null
        when (active) {
            is Session.Entity -> if (hit is RaycastHit.Entity) active.onPicked(hit.entity)
            is Session.Block -> if (hit is RaycastHit.Block) active.onPicked(hit.pos, hit.face)
        }
        UiManager.resume()
    }

    private fun raycast(active: Session): RaycastHit? = when (active) {
        is Session.Entity -> Platform.raycast.lookingAtCamera(active.reach, includeEntities = true) as? RaycastHit.Entity
        is Session.Block -> Platform.raycast.lookingAtCamera(active.reach, includeEntities = false) as? RaycastHit.Block
    }

    private fun highlightBox(active: Session, tickDelta: Float): Box3d? = when (val hit = raycast(active)) {
        is RaycastHit.Entity -> Platform.world.entityRenderBox(hit.entity.uuid, tickDelta)
        is RaycastHit.Block -> Box3d(
            Vec3d(hit.pos.x.toDouble(), hit.pos.y.toDouble(), hit.pos.z.toDouble()),
            Vec3d(hit.pos.x + 1.0, hit.pos.y + 1.0, hit.pos.z + 1.0),
        )
        null -> null
    }

    private fun hoveredLabel(active: Session): String? = when (val hit = raycast(active)) {
        is RaycastHit.Entity -> (active as? Session.Entity)?.labelOf?.invoke(hit.entity)?.takeIf { it.isNotBlank() }
        is RaycastHit.Block -> hit.blockId.substringAfter(':').takeIf { it.isNotBlank() }
        null -> null
    }

    private fun drawIndicator(active: Session) {
        val targetName = hoveredLabel(active)
        val headline = if (targetName != null) "${active.prompt}: $targetName" else active.prompt
        val cancelHint = I18n.trOr("blackaddons.picker.cancel", "Esc or right-click: cancel")
        val card = column(spacing = LINE_GAP) {
            text(headline, TextStyle.SMALL_PRIMARY_MEDIUM)
            text(cancelHint, TextStyle.SMALL_MUTED)
        }.padded(PAD_X, PAD_Y)
            .background(Theme.BACKGROUND.withAlpha(CARD_ALPHA), Theme.RADIUS_SMALL)
            .bordered(Theme.BORDER.withAlpha(140), Theme.RADIUS_SMALL)
        val factor = UiScaling.hudFactor
        Render.push()
        Render.scale(factor, factor)
        card.draw(
            (Platform.window.scaledWidth / factor - card.width) / 2f,
            (Platform.window.scaledHeight / factor - card.height) / 2f + INDICATOR_OFFSET_Y,
        )
        Render.pop()
    }
}
