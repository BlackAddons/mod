package org.blackaddons.platform.compat

import com.mojang.blaze3d.pipeline.RenderTarget
import com.mojang.blaze3d.pipeline.TextureTarget
import com.mojang.blaze3d.platform.InputConstants
import com.mojang.blaze3d.platform.NativeImage
import com.mojang.blaze3d.systems.RenderSystem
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
import net.minecraft.client.gui.GuiPipeline
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.components.inventory.SlotWidget
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent
import net.minecraft.client.gui.screens.inventory.tooltip.DefaultTooltipPositioner
import net.minecraft.client.multiplayer.ClientPacketListener
import net.minecraft.client.renderer.Sheets
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.client.renderer.SubmitNodeStorage
import net.minecraft.client.renderer.chunk.ChunkSectionLayer
import net.minecraft.client.renderer.feature.TextFeatureRenderer
import net.minecraft.client.renderer.oit.OitStage
import net.minecraft.client.renderer.pipeline.RenderPipelines
import net.minecraft.client.renderer.pipeline.variant.TextRenderPipelineVariant
import net.minecraft.client.renderer.rendertype.RenderSetup
import net.minecraft.client.renderer.rendertype.RenderType
import net.minecraft.client.renderer.texture.ExternalTextureProvider
import net.minecraft.client.renderer.texture.TextureAtlasSprite
import net.minecraft.client.renderer.texture.TextureResources
import net.minecraft.client.resources.model.geometry.BakedQuad
import net.minecraft.commands.ParseContext
import net.minecraft.commands.arguments.ValidationWrapper
import net.minecraft.commands.arguments.item.ItemArgument
import net.minecraft.commands.arguments.item.ItemInput
import net.minecraft.commands.suggestions.SuggestionContext
import net.minecraft.core.HolderLookup
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.ComponentContents
import net.minecraft.network.chat.FormattedText
import net.minecraft.network.chat.Style
import net.minecraft.network.protocol.game.ClientboundExplodePacket
import net.minecraft.network.protocol.game.ClientboundPlayerChatPacket
import net.minecraft.resources.Identifier
import net.minecraft.server.packs.PackMetadataResources
import net.minecraft.server.permissions.PermissionSet
import net.minecraft.util.FormattedCharSequence
import net.minecraft.util.Util
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.player.Player
import net.minecraft.world.flag.FeatureFlags
import net.minecraft.world.inventory.Slot
import net.minecraft.world.level.material.FluidIds
import net.minecraft.world.level.material.FluidState
import net.minecraft.world.level.pathfinder.PathType
import org.blackaddons.blackskija.api.screen.SkijaScreen
import org.blackaddons.platform.features.impl.visual.fme.FmeBlockRemapper
import org.blackaddons.platform.impl.WindowIcons
import org.blackaddons.platform.mixin.command.CommandBoxAccessor
import org.blackaddons.platform.mixin.gui.AbstractContainerScreenAccessor
import org.blackaddons.platform.mixin.gui.ContainerHoverAccessor
import org.blackaddons.platform.mixin.gui.ContainerSlotGroupsAccessor
import org.joml.Matrix4f
import java.util.Optional
import java.util.concurrent.CompletableFuture
import java.util.function.Function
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

private fun textPipeline(variant: TextRenderPipelineVariant) =
    Function<OitStage?, RenderPipeline?> { stage -> RenderPipelines.text(RenderPipelines.TextParameters(variant, stage)) }

private val emitOrderTextPolygonOffset = Util.memoize<Identifier, RenderType> { texture ->
    RenderType.create(
        "ba_text_polygon_offset",
        RenderSetup.builder(textPipeline(TextRenderPipelineVariant.WORLD_POLYGON_OFFSET)).withTexture("Sampler0", texture).useLightmap().createRenderSetup(),
    )
}

private val emitOrderGrayscaleTextPolygonOffset = Util.memoize<Identifier, RenderType> { texture ->
    RenderType.create(
        "ba_text_grayscale_polygon_offset",
        RenderSetup.builder(textPipeline(TextRenderPipelineVariant.WORLD_GRAYSCALE_POLYGON_OFFSET)).withTexture("Sampler0", texture).useLightmap().createRenderSetup(),
    )
}

internal fun emitOrderPolygonOffsetText(texture: Identifier, colored: Boolean): RenderType =
    (if (colored) emitOrderTextPolygonOffset else emitOrderGrayscaleTextPolygonOffset).apply(texture)

/* Vanilla's see-through grayscale text sorts by distance without depth, so a shadow can land on its glyph. */
private val emitOrderGrayscaleTextSeeThrough = Util.memoize<Identifier, RenderType> { texture ->
    RenderType.create(
        "ba_text_grayscale_see_through",
        RenderSetup.nonOitBuilder(
            RenderPipelines.text(RenderPipelines.TextParameters(TextRenderPipelineVariant.WORLD_GRAYSCALE_SEE_THROUGH, null)),
        ).withTexture("Sampler0", texture).useLightmap().createRenderSetup(),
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
) = image.writeToGpuTexture(encoder, texture, 0, 0, x, y)

internal fun GuiGraphicsExtractor.drawTooltip(font: Font, lines: List<ClientTooltipComponent>, x: Int, y: Int) =
    tooltip(font, lines, x, y, DefaultTooltipPositioner.INSTANCE, null, 1)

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
internal typealias SuggestionSource = SuggestionContext

@Suppress("UNCHECKED_CAST")
internal fun ClientPacketListener.serverCommandRoot(): CommandNode<SuggestionSource> =
    (commandSuggestions() as CommandBoxAccessor<SuggestionSource>).`blackaddons$getDispatcher`().root

internal fun ClientPacketListener.completeServerCommand(command: String, source: SuggestionSource): CompletableFuture<Suggestions> =
    commandSuggestions().parse(command, source).computeSuggestions(command.length)

/** Style-resolving visit; 26.4 renamed it `visitUnbounded`. */
internal fun <T : Any> FormattedText.visitStyled(consumer: FormattedText.StyledContentConsumer<T>, style: Style): Optional<T> =
    visitUnbounded(consumer, style)

internal fun <T : Any> ComponentContents.visitPlain(consumer: FormattedText.ContentConsumer<T>): Optional<T> = visitUnbounded(consumer)

/** 26.4 sends explosion knockback as a `ClientboundAddEntityMotionPacket` instead. */
internal fun ClientboundExplodePacket.knocksPlayer(): Boolean = false

internal val STICKY_PATH: PathType = PathType.STICKY

internal fun parseItemInput(text: String, registries: HolderLookup.Provider): ItemInput =
    ItemArgument.INSTANCE.parse(
        StringReader(text),
        ParseContext.Simple(PermissionSet.NO_PERMISSIONS, registries, FeatureFlags.VANILLA_SET, ValidationWrapper.Provider.IMMEDIATE),
    )

internal val GUI_TEXTURED: GuiPipeline = GuiPipeline.TEXTURED

/** 26.4 made `visible` protected. */
internal var AbstractWidget.shown: Boolean
    get() = isVisible
    set(value) {
        isVisible = value
    }

internal fun HudElement.hiddenWhen(hidden: () -> Boolean) = HudElement { graphics ->
    if (!hidden()) extractRenderState(graphics)
}

/** A [SkijaScreen] whose frame needs the cursor; 26.4 moved it from the parameters onto the graphics. */
abstract class CursorSkijaScreen(title: Component) : SkijaScreen(title) {
    final override fun extractRenderState(graphics: GuiGraphicsExtractor) {
        super.extractRenderState(graphics)
        extractFrame(graphics, graphics.mouseX(), graphics.mouseY(), graphics.partialTicks())
    }

    protected abstract fun extractFrame(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, partialTick: Float)
}

internal fun textureViewOf(id: Identifier): GpuTextureView = Minecraft.getInstance().textureManager.getTexture(id).textureView()

/* CPU copy plus GPU texture; the texture manager never closes an external texture, so we do. */
private class ImageTexture(var pixels: NativeImage, val resources: TextureResources) : AutoCloseable {
    override fun close() {
        resources.close()
        pixels.close()
    }
}

/* Textures filled from a NativeImage, by id; client thread. 26.4 dropped DynamicTexture. */
private val imageTextures = HashMap<Identifier, ImageTexture>()

/** Takes ownership of [image]. */
internal fun registerImageTexture(id: Identifier, name: String, image: NativeImage) {
    val texture = ImageTexture(image, TextureResources.from2dImage({ name }, image))
    imageTextures.put(id, texture)?.close()
    Minecraft.getInstance().textureManager.registerProvider(id, ExternalTextureProvider(texture.resources))
}

internal fun imageTexturePixels(id: Identifier): NativeImage = imageTextures.getValue(id).pixels

/** Takes ownership of [image] and closes the one it replaces. */
internal fun updateImageTexture(id: Identifier, image: NativeImage) {
    val texture = imageTextures.getValue(id)
    image.writeToGpuTexture(RenderSystem.getDevice().createCommandEncoder(), texture.resources.texture(), 0, 0, 0, 0)
    texture.pixels.close()
    texture.pixels = image
}

internal fun releaseImageTexture(id: Identifier) {
    Minecraft.getInstance().textureManager.release(id)
    imageTextures.remove(id)?.close()
}

/** The scissor a prepared render type bakes in; 26.4 stopped baking it in. */
internal class PreparedScissor {
    fun matchesCurrent(): Boolean = true

    fun syncToCurrent() = Unit
}

/** 26.4 merged the flowing fluids into their source, and deprecated the tags that grouped them. */
internal fun FluidState.isWater() = `is`(FluidIds.WATER)

internal fun FluidState.isLava() = `is`(FluidIds.LAVA)

/** 26.4 keeps one color per quad instead of one per vertex. */
internal fun QuadInstance.multiplyTint(tint: Int) = setColor(FmeBlockRemapper.multiplyTint(getColor(), tint))

/** 26.4 reads the hovered slot from the mouse instead of a field. */
internal fun AbstractContainerScreen<*>.hoveredSlot(): Slot? = (this as ContainerHoverAccessor).`blackaddons$getHoveredSlot`()?.slot()

/** 26.4 hit-tests a slot widget placed once from its slot, so a moved slot moves its widget too. */
internal fun AbstractContainerScreen<*>.syncSlotWidget(slot: Slot) {
    for (group in (this as ContainerSlotGroupsAccessor).`blackaddons$getSlotGroups`()) {
        val widget = group.children().firstOrNull { it.slot() === slot } ?: continue
        place(widget)
        return
    }
}

/** Every slot widget, after `topPos` moved: vanilla only follows `leftPos`. */
internal fun AbstractContainerScreen<*>.syncSlotWidgets() {
    for (group in (this as ContainerSlotGroupsAccessor).`blackaddons$getSlotGroups`()) group.children().forEach(::place)
}

/* Where vanilla's constructor puts it. */
private fun AbstractContainerScreen<*>.place(widget: SlotWidget) {
    val pos = this as AbstractContainerScreenAccessor
    val slot = widget.slot()
    widget.setPosition(slot.x + pos.`blackaddons$getLeftPos`() - 1, slot.y + pos.`blackaddons$getTopPos`() - 1)
}
