package org.blackaddons.platform.compat

import com.mojang.blaze3d.pipeline.RenderTarget
import com.mojang.blaze3d.pipeline.TextureTarget
import com.mojang.blaze3d.platform.InputConstants
import com.mojang.blaze3d.platform.NativeImage
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.systems.ScissorState
import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.blaze3d.vertex.QuadInstance
import com.mojang.brigadier.StringReader
import com.mojang.brigadier.suggestion.Suggestions
import com.mojang.brigadier.tree.CommandNode
import com.mojang.renderpearl.api.GpuFormat
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent
import net.minecraft.client.gui.screens.inventory.tooltip.DefaultTooltipPositioner
import net.minecraft.client.multiplayer.ClientPacketListener
import net.minecraft.client.multiplayer.ClientSuggestionProvider
import net.minecraft.client.renderer.RenderPipelines
import net.minecraft.client.renderer.Sheets
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.client.renderer.SubmitNodeStorage
import net.minecraft.client.renderer.chunk.ChunkSectionLayer
import net.minecraft.client.renderer.feature.TextFeatureRenderer
import net.minecraft.client.renderer.rendertype.RenderSetup
import net.minecraft.client.renderer.rendertype.RenderType
import net.minecraft.client.renderer.texture.DynamicTexture
import net.minecraft.client.renderer.texture.TextureAtlasSprite
import net.minecraft.client.resources.model.geometry.BakedQuad
import net.minecraft.commands.CommandBuildContext
import net.minecraft.commands.arguments.item.ItemArgument
import net.minecraft.commands.arguments.item.ItemInput
import net.minecraft.core.HolderLookup
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.ComponentContents
import net.minecraft.network.chat.FormattedText
import net.minecraft.network.chat.Style
import net.minecraft.network.protocol.game.ClientboundExplodePacket
import net.minecraft.network.protocol.game.ClientboundPlayerChatPacket
import net.minecraft.resources.Identifier
import net.minecraft.server.packs.PackMetadataResources
import net.minecraft.tags.FluidTags
import net.minecraft.util.FormattedCharSequence
import net.minecraft.util.Util
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.player.Player
import net.minecraft.world.flag.FeatureFlags
import net.minecraft.world.inventory.Slot
import net.minecraft.world.level.material.FluidState
import net.minecraft.world.level.pathfinder.PathType
import org.blackaddons.blackskija.api.screen.SkijaScreen
import org.blackaddons.platform.features.impl.visual.fme.FmeBlockRemapper
import org.blackaddons.platform.impl.WindowIcons
import org.blackaddons.platform.mixin.gui.ContainerHoverAccessor
import org.joml.Matrix4f
import java.util.Optional
import java.util.concurrent.CompletableFuture
import kotlin.math.roundToInt

/**
 * Where versions disagree on where something lives, so mod/platform/shared stays one source. A platform missing one
 * won't compile. API-shape differences only, behavioral ones get their own file.
 */

internal fun Minecraft.releaseCursorAt(x: Double, y: Double) = InputConstants.releaseMouse(window, x, y)

internal fun Minecraft.textInputFocusChanged(owner: Any, focused: Boolean) =
    textInputManager().onTextInputFocusChange(owner, focused)

internal fun newViewTarget(label: String, width: Int, height: Int): RenderTarget =
    TextureTarget(label, width, height, GpuFormat.RGBA8_UNORM, GpuFormat.D32_FLOAT)

internal fun LevelRenderContext.drawText(
    stack: PoseStack, font: Font, text: FormattedCharSequence, x: Float,
    displayMode: Font.DisplayMode, light: Int, color: Int,
) {
    val collector = submitNodeCollector()
    val afterTerrain = collector.afterTerrain()
    /* Improved Transparency folds afterTerrain into OIT, and see-through text types have no OIT pipelines. */
    val oitSeeThrough = displayMode == Font.DisplayMode.SEE_THROUGH && afterTerrain === collector.oitTranslucent()
    if (afterTerrain == null || oitSeeThrough) {
        collector.submitText(stack, x, 0f, text, false, displayMode, light, color, 0, 0)
    } else {
        afterTerrain.submit(TextFeatureRenderer.Submit(
            Matrix4f(stack.last().pose()), displayMode, light,
            TextFeatureRenderer.Content.Text(x, 0f, text, false, color, 0, 0),
        ))
    }
}

private fun SubmitNodeCollector.oitTranslucent() =
    (this as? SubmitNodeStorage)?.order(0)?.oitTranslucent

private val emitOrderTextPolygonOffset = Util.memoize<Identifier, RenderType> { texture ->
    RenderType.create(
        "ba_text_polygon_offset",
        RenderSetup.builder(RenderPipelines.TEXT_POLYGON_OFFSET).setOitPipelines(RenderPipelines.OIT_TEXT_POLYGON_OFFSET).withTexture("Sampler0", texture).useLightmap().createRenderSetup(),
    )
}

private val emitOrderGrayscaleTextPolygonOffset = Util.memoize<Identifier, RenderType> { texture ->
    RenderType.create(
        "ba_text_grayscale_polygon_offset",
        RenderSetup.builder(RenderPipelines.TEXT_GRAYSCALE_POLYGON_OFFSET).setOitPipelines(RenderPipelines.OIT_TEXT_GRAYSCALE_POLYGON_OFFSET).withTexture("Sampler0", texture).useLightmap().createRenderSetup(),
    )
}

internal fun emitOrderPolygonOffsetText(texture: Identifier, colored: Boolean): RenderType =
    (if (colored) emitOrderTextPolygonOffset else emitOrderGrayscaleTextPolygonOffset).apply(texture)

/* Vanilla's see-through grayscale text sorts by distance without depth, so a shadow can land on its glyph. */
private val emitOrderGrayscaleTextSeeThrough = Util.memoize<Identifier, RenderType> { texture ->
    RenderType.create(
        "ba_text_grayscale_see_through",
        RenderSetup.builder(RenderPipelines.TEXT_GRAYSCALE_SEE_THROUGH).withTexture("Sampler0", texture).useLightmap().createRenderSetup(),
    )
}

internal fun emitOrderSeeThroughText(texture: Identifier, colored: Boolean, vanilla: RenderType): RenderType =
    if (colored) vanilla else emitOrderGrayscaleTextSeeThrough.apply(texture)

internal fun uploadFontMask(
    encoder: CommandEncoder,
    texture: GpuTexture,
    image: NativeImage,
    x: Int,
    y: Int,
) = encoder.writeToTexture(texture, image, 0, 0, x, y)

internal fun GuiGraphicsExtractor.drawTooltip(font: Font, lines: List<ClientTooltipComponent>, x: Int, y: Int) =
    tooltip(font, lines, x, y, DefaultTooltipPositioner.INSTANCE, null, true)

internal fun Player.swingLikeStartUseItem(result: InteractionResult) {
    if ((result as? InteractionResult.Success)?.swingSource() == InteractionResult.SwingSource.PREDICTED) {
        swing(InteractionHand.MAIN_HAND, mainHandItem.interactAnimation, false)
    }
}

internal fun blockMaterial(sprite: TextureAtlasSprite, layer: ChunkSectionLayer) =
    BakedQuad.MaterialInfo(
        sprite, layer,
        Sheets.cutoutBlockItemSheet(), Sheets.cutoutBlockItemGlintSheet(), Sheets.cutoutBlockItemGlintSpecialSheet(),
        -1, null, 0,
    )

internal fun BakedQuad.MaterialInfo.withSprite(sprite: TextureAtlasSprite, replacement: BakedQuad.MaterialInfo?) =
    BakedQuad.MaterialInfo(
        sprite,
        replacement?.layer() ?: layer(),
        replacement?.itemRenderType() ?: itemRenderType(),
        replacement?.itemGlintRenderType() ?: itemGlintRenderType(),
        replacement?.itemGlintSpecialRenderType() ?: itemGlintSpecialRenderType(),
        -1,
        shadeDirectionOverride(),
        replacement?.lightEmission() ?: lightEmission(),
    )

internal fun ClientboundPlayerChatPacket.unsignedContentOrNull(): Component? = unsignedContent().orElse(null)

/** 26.3 reads window icons through `PackMetadataResources`, from the full vanilla pack. */
internal fun Minecraft.setWindowIcon(files: Map<String, ByteArray>?) {
    val vanilla: PackMetadataResources = vanillaPackResources.fullResources()
    val pack = files?.let {
        object : PackMetadataResources by vanilla {
            override fun getRootResource(vararg path: String) =
                WindowIcons.rootResource(it, path) ?: vanilla.getRootResource(*path)
        }
    } ?: vanilla
    window.setIcon(pack, WindowIcons.iconSet(custom = files != null))
}

/* 26.3 dropped Window.getRefreshRate, so we ask the monitor under the window instead. */
internal fun Minecraft.displayRefreshRate(): Int? =
    window.findBestMonitor()?.currentMode()?.refreshRate?.roundToInt()?.takeIf { it > 0 }

/* Server command tree the chat box highlights and tab-completes against. */
internal typealias SuggestionSource = ClientSuggestionProvider

internal fun ClientPacketListener.serverCommandRoot(): CommandNode<SuggestionSource> = commands.root

internal fun ClientPacketListener.completeServerCommand(command: String, source: SuggestionSource): CompletableFuture<Suggestions> =
    commands.getCompletionSuggestions(commands.parse(command, source), command.length)

/** Style-resolving visit; 26.4 renamed it `visitUnbounded`. */
internal fun <T : Any> FormattedText.visitStyled(consumer: FormattedText.StyledContentConsumer<T>, style: Style): Optional<T> =
    visit(consumer, style)

internal fun <T : Any> ComponentContents.visitPlain(consumer: FormattedText.ContentConsumer<T>): Optional<T> = visit(consumer)

internal fun ClientboundExplodePacket.knocksPlayer(): Boolean = playerKnockback().filter { it.lengthSqr() > 0.0 }.isPresent

internal val STICKY_PATH: PathType = PathType.STICKY_HONEY

internal fun parseItemInput(text: String, registries: HolderLookup.Provider): ItemInput =
    ItemArgument.item(CommandBuildContext.simple(registries, FeatureFlags.VANILLA_SET)).parse(StringReader(text))

internal val GUI_TEXTURED: GuiPipeline = RenderPipelines.GUI_TEXTURED

/** 26.4 made `visible` protected. */
internal var AbstractWidget.shown: Boolean
    get() = visible
    set(value) {
        visible = value
    }

internal fun HudElement.hiddenWhen(hidden: () -> Boolean) = HudElement { graphics, delta ->
    if (!hidden()) extractRenderState(graphics, delta)
}

/** A [SkijaScreen] whose frame needs the cursor; 26.4 moved it from the parameters onto the graphics. */
abstract class CursorSkijaScreen(title: Component) : SkijaScreen(title) {
    final override fun extractRenderState(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.extractRenderState(graphics, mouseX, mouseY, partialTick)
        extractFrame(graphics, mouseX, mouseY, partialTick)
    }

    protected abstract fun extractFrame(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, partialTick: Float)
}

internal fun textureViewOf(id: Identifier): GpuTextureView = Minecraft.getInstance().textureManager.getTexture(id).textureView

/* Textures filled from a NativeImage, by id; client thread. 26.4 dropped DynamicTexture. */
private val imageTextures = HashMap<Identifier, DynamicTexture>()

/** Takes ownership of [image]. */
internal fun registerImageTexture(id: Identifier, name: String, image: NativeImage) {
    val texture = DynamicTexture({ name }, image)
    imageTextures[id] = texture
    Minecraft.getInstance().textureManager.register(id, texture)
}

internal fun imageTexturePixels(id: Identifier): NativeImage = imageTextures.getValue(id).pixels

/** Takes ownership of [image] and closes the one it replaces. */
internal fun updateImageTexture(id: Identifier, image: NativeImage) {
    val texture = imageTextures.getValue(id)
    texture.pixels = image
    texture.upload()
}

internal fun releaseImageTexture(id: Identifier) {
    imageTextures.remove(id)
    Minecraft.getInstance().textureManager.release(id)
}

/** The scissor a prepared render type bakes in; 26.4 stopped baking it in. */
internal class PreparedScissor {
    private val state = ScissorState()

    fun matchesCurrent(): Boolean {
        val other = RenderSystem.getScissorStateForRenderTypeDraws()
        return state.enabled() == other.enabled() && (!state.enabled() || state.x() == other.x() &&
            state.y() == other.y() && state.width() == other.width() && state.height() == other.height())
    }

    fun syncToCurrent() = state.setFrom(RenderSystem.getScissorStateForRenderTypeDraws())
}

internal fun FluidState.isWater() = `is`(FluidTags.WATER)

internal fun FluidState.isLava() = `is`(FluidTags.LAVA)

/** 26.4 keeps one color per quad instead of one per vertex. */
internal fun QuadInstance.multiplyTint(tint: Int) {
    for (vertex in 0 until 4) setColor(vertex, FmeBlockRemapper.multiplyTint(getColor(vertex), tint))
}

/** 26.4 reads the hovered slot from the mouse instead of a field. */
internal fun AbstractContainerScreen<*>.hoveredSlot(): Slot? = (this as ContainerHoverAccessor).`blackaddons$getHoveredSlot`()

/** 26.4 hit-tests a slot widget placed once from its slot; here vanilla reads the moved slot itself. */
internal fun AbstractContainerScreen<*>.syncSlotWidget(slot: Slot) = Unit


/** Every slot widget, after `topPos` moved; here vanilla reads `topPos` itself. */
internal fun AbstractContainerScreen<*>.syncSlotWidgets() = Unit
