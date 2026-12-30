package org.blackaddons.platform.impl.world

import com.mojang.blaze3d.pipeline.RenderPipeline
import com.mojang.blaze3d.vertex.DefaultVertexFormat
import com.mojang.renderpearl.api.pipeline.*
import net.minecraft.client.renderer.BindGroupLayouts
import net.minecraft.client.renderer.oit.OitStage
import net.minecraft.client.renderer.pipeline.RenderPipelines
import net.minecraft.client.renderer.pipeline.variant.LineRenderPipelineVariant
import net.minecraft.client.renderer.rendertype.RenderSetup
import net.minecraft.client.renderer.rendertype.RenderType
import org.blackaddons.platform.util.modId

/**
 * Depth-tested and see-through render types for world geometry. Vanilla has no POSITION_COLOR filled-triangle
 * pipeline, hence [FILLED]. Every layer blends, so Improved Transparency routes it through OIT: each layer has one
 * pipeline per OIT stage, built like vanilla's dynamic pipelines, with the layer's depth state on every stage.
 */
internal object WorldRenderLayers {

    // ALWAYS_PASS without depth write draws through terrain. Declared first: object initializers run in source order.
    private val NO_DEPTH = DepthStencilState(CompareOp.ALWAYS_PASS, false)
    private val DEPTH_BIAS = DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false, 1f, 1f)
    private val LINES_DEPTH_BIAS = DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, true, 1f, 1f)
    private val FILLED_DEPTH = DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false)

    val LINES: RenderType = RenderType.create(
        "ba_lines",
        RenderSetup.builder { stage ->
            RenderPipelines.lines(RenderPipelines.LinesParameters(LineRenderPipelineVariant.TRANSLUCENT, stage))
        }.createRenderSetup(),
    )
    val LINES_DEPTH_BIASED: RenderType =
        layer("ba_lines_depth_biased", "lines_depth_biased", ::linesBuilder, LINES_DEPTH_BIAS, DEPTH_BIAS, IrisCompat::assignLinesIfLoaded)
    val LINES_THROUGH: RenderType = layer("ba_lines_through", "lines_through_walls", ::linesBuilder, NO_DEPTH, NO_DEPTH)
    val FILLED: RenderType = layer("ba_filled", "filled", ::filledBuilder, FILLED_DEPTH, null)
    val FILLED_DEPTH_BIASED: RenderType = layer("ba_filled_depth_biased", "filled_depth_biased", ::filledBuilder, DEPTH_BIAS, DEPTH_BIAS)
    val FILLED_THROUGH: RenderType = layer("ba_filled_through", "filled_through_walls", ::filledBuilder, NO_DEPTH, NO_DEPTH)

    val LINES_GLOW_THROUGH: RenderType get() = LINES_THROUGH
    val FILLED_GLOW_THROUGH: RenderType get() = FILLED_THROUGH

    private fun linesBuilder(): RenderPipeline.Builder =
        RenderPipeline.builder(RenderPipelines.GLOBALS_SNIPPET)
            .withBindGroupLayout(BindGroupLayouts.PROJECTION)
            .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
            .withBindGroupLayout(BindGroupLayouts.FOG)
            .withVertexShader("core/rendertype_lines")
            .withFragmentShader("core/rendertype_lines")
            .withCull(false)
            .withVertexBinding(0, DefaultVertexFormat.POSITION_COLOR_NORMAL_LINE_WIDTH)
            .withPrimitiveTopology(PrimitiveTopology.LINES)

    private fun filledBuilder(): RenderPipeline.Builder =
        RenderPipeline.builder(RenderPipelines.GLOBALS_SNIPPET)
            .withBindGroupLayout(BindGroupLayouts.PROJECTION)
            .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
            .withVertexShader("core/position_color")
            .withFragmentShader("core/position_color")
            .withCull(true)
            .withVertexBinding(0, DefaultVertexFormat.POSITION_COLOR)
            .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)

    /* [depth] is the normal pass's depth state, [oitDepth] overrides the OIT snippets' own (null keeps theirs). */
    private fun layer(
        type: String,
        name: String,
        base: () -> RenderPipeline.Builder,
        depth: DepthStencilState,
        oitDepth: DepthStencilState?,
        onNormal: (RenderPipeline) -> Unit = {},
    ): RenderType {
        val normal = base()
            .withColorTargetState(ColorTargetState(BlendFunction.TRANSLUCENT))
            .withDepthStencilState(depth)
            .withLocation(modId("pipeline/$name"))
            .build()
            .also(onNormal)
        val oit = OitStage.entries.associateWith { stage ->
            base().withSnippet(oitSnippet(stage))
                .apply { if (oitDepth != null) withDepthStencilState(oitDepth) }
                .withLocation(modId("pipeline/${name}_${stage.name.lowercase()}"))
                .build()
        }
        return RenderType.create(type, RenderSetup.builder { stage -> stage?.let(oit::getValue) ?: normal }.createRenderSetup())
    }

    private fun oitSnippet(stage: OitStage): RenderPipeline.Snippet = when (stage) {
        OitStage.DEPTH_BOUNDS -> RenderPipelines.OIT_DEPTH_BOUNDS_SNIPPET
        OitStage.TRANSMITTANCE -> RenderPipelines.OIT_TRANSMITTANCE_SNIPPET
        OitStage.ACCUMULATE -> RenderPipelines.OIT_ACCUMULATE_SNIPPET
    }
}
