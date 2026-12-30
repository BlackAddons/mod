package org.blackaddons.platform.impl.world

import com.mojang.blaze3d.GpuFormat
import com.mojang.blaze3d.buffers.GpuBuffer
import com.mojang.blaze3d.pipeline.BindGroupLayout
import com.mojang.blaze3d.pipeline.BlendFunction
import com.mojang.blaze3d.pipeline.ColorTargetState
import com.mojang.blaze3d.pipeline.RenderPipeline
import com.mojang.blaze3d.pipeline.RenderTarget
import com.mojang.blaze3d.platform.BlendFactor
import com.mojang.blaze3d.shaders.UniformType
import com.mojang.blaze3d.systems.CommandEncoder
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.textures.FilterMode
import com.mojang.blaze3d.textures.GpuSampler
import com.mojang.blaze3d.textures.GpuTextureView
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.BindGroupLayouts
import net.minecraft.client.renderer.RenderPipelines
import net.minecraft.client.renderer.rendertype.OutputTarget
import net.minecraft.resources.Identifier
import org.blackaddons.core.log.Log
import org.blackaddons.platform.compat.newViewTarget
import org.blackaddons.platform.util.modId
import org.joml.Vector4f
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Optional

/**
 * 3-level Dual-Kawase mip-pyramid post-process bloom for world overlay geometry and entity outlines.
 * Keeps every blur tap within ~1 texel per mip so thin 1-2px lines glow smoothly without ghosting or
 * striping, and premultiplies straight-alpha outline targets so entity interiors stay clear.
 */
internal object WorldBloomPost {

    private val ZERO = Vector4f(0f, 0f, 0f, 0f)

    private val PARAMS_LAYOUT: BindGroupLayout =
        BindGroupLayout.builder().withUniform("BloomParams", UniformType.UNIFORM_BUFFER).build()

    private val SEED_ADD_PIPELINE: RenderPipeline by lazy {
        RenderPipelines.register(
            RenderPipeline.builder(RenderPipelines.POST_PROCESSING_SNIPPET)
                .withLocation(modId("pipeline/world_bloom_seed"))
                .withVertexShader(Identifier.withDefaultNamespace("core/screenquad"))
                .withFragmentShader(modId("post/world_bloom_seed"))
                .withBindGroupLayout(BindGroupLayouts.IN_SAMPLER)
                .withBindGroupLayout(PARAMS_LAYOUT)
                .withColorTargetState(
                    ColorTargetState(
                        Optional.of(BlendFunction(BlendFactor.ONE, BlendFactor.ONE)),
                        GpuFormat.RGBA8_UNORM,
                        ColorTargetState.WRITE_ALL,
                    ),
                )
                .build(),
        )
    }

    private val BLUR_REPLACE_PIPELINE: RenderPipeline by lazy {
        RenderPipelines.register(
            RenderPipeline.builder(RenderPipelines.POST_PROCESSING_SNIPPET)
                .withLocation(modId("pipeline/world_bloom_blur"))
                .withVertexShader(Identifier.withDefaultNamespace("core/screenquad"))
                .withFragmentShader(modId("post/world_bloom_blur"))
                .withBindGroupLayout(BindGroupLayouts.IN_SAMPLER)
                .withBindGroupLayout(PARAMS_LAYOUT)
                .withColorTargetState(ColorTargetState(Optional.empty(), GpuFormat.RGBA8_UNORM, ColorTargetState.WRITE_ALL))
                .build(),
        )
    }

    private val BLUR_ADD_PIPELINE: RenderPipeline by lazy {
        RenderPipelines.register(
            RenderPipeline.builder(RenderPipelines.POST_PROCESSING_SNIPPET)
                .withLocation(modId("pipeline/world_bloom_upsample"))
                .withVertexShader(Identifier.withDefaultNamespace("core/screenquad"))
                .withFragmentShader(modId("post/world_bloom_blur"))
                .withBindGroupLayout(BindGroupLayouts.IN_SAMPLER)
                .withBindGroupLayout(PARAMS_LAYOUT)
                .withColorTargetState(
                    ColorTargetState(
                        Optional.of(BlendFunction(BlendFactor.ONE, BlendFactor.ONE)),
                        GpuFormat.RGBA8_UNORM,
                        ColorTargetState.WRITE_ALL,
                    ),
                )
                .build(),
        )
    }

    private val COMPOSITE_PIPELINE: RenderPipeline by lazy {
        RenderPipelines.register(
            RenderPipeline.builder(RenderPipelines.POST_PROCESSING_SNIPPET)
                .withLocation(modId("pipeline/world_bloom_composite"))
                .withVertexShader(Identifier.withDefaultNamespace("core/screenquad"))
                .withFragmentShader(modId("post/world_bloom_composite"))
                .withBindGroupLayout(BindGroupLayouts.IN_SAMPLER)
                .withBindGroupLayout(PARAMS_LAYOUT)
                .withColorTargetState(
                    ColorTargetState(
                        Optional.of(BlendFunction(BlendFactor.ONE, BlendFactor.ONE)),
                        GpuFormat.RGBA8_UNORM,
                        ColorTargetState.WRITE_COLOR,
                    ),
                )
                .build(),
        )
    }

    val OUTPUT_TARGET: OutputTarget = OutputTarget("ba_world_bloom") { sourceTarget() }

    private var srcTarget: RenderTarget? = null
    private var mip1: RenderTarget? = null
    private var mip1Scratch: RenderTarget? = null
    private var mip2: RenderTarget? = null
    private var mip3: RenderTarget? = null

    private var uniformBufs: Array<GpuBuffer>? = null
    private val staging: ByteBuffer = ByteBuffer.allocateDirect(16).order(ByteOrder.nativeOrder())

    private var geometryDirty = false
    private var geomRadius = 1.0f
    private var geomIntensity = 1.0f
    private var failed = false

    fun markGeometryGlow(radius: Float, intensity: Float) {
        if (!geometryDirty) {
            geomRadius = radius
            geomIntensity = intensity
            geometryDirty = true
        } else {
            if (radius > geomRadius) geomRadius = radius
            if (intensity > geomIntensity) geomIntensity = intensity
        }
    }

    fun sourceTarget(): RenderTarget {
        val window = Minecraft.getInstance().window
        val w = window.width.coerceAtLeast(1)
        val h = window.height.coerceAtLeast(1)
        val existing = srcTarget
        if (existing != null && existing.width == w && existing.height == h) return existing
        existing?.destroyBuffers()
        val fresh = newViewTarget("ba_world_bloom_src", w, h)
        fresh.colorTexture?.let { RenderSystem.getDevice().createCommandEncoder().clearColorTexture(it, ZERO) }
        srcTarget = fresh
        return fresh
    }

    private fun ensurePyramid(fullW: Int, fullH: Int) {
        val w1 = (fullW / 2).coerceAtLeast(1)
        val h1 = (fullH / 2).coerceAtLeast(1)
        val existing = mip1
        if (existing != null && existing.width == w1 && existing.height == h1 && mip2 != null && mip3 != null && mip1Scratch != null) {
            return
        }
        mip1?.destroyBuffers()
        mip1Scratch?.destroyBuffers()
        mip2?.destroyBuffers()
        mip3?.destroyBuffers()
        val w2 = (w1 / 2).coerceAtLeast(1)
        val h2 = (h1 / 2).coerceAtLeast(1)
        val w3 = (w2 / 2).coerceAtLeast(1)
        val h3 = (h2 / 2).coerceAtLeast(1)
        mip1 = newViewTarget("ba_world_bloom_m1", w1, h1)
        mip1Scratch = newViewTarget("ba_world_bloom_m1s", w1, h1)
        mip2 = newViewTarget("ba_world_bloom_m2", w2, h2)
        mip3 = newViewTarget("ba_world_bloom_m3", w3, h3)
    }

    private fun uniformBuffers(): Array<GpuBuffer> {
        uniformBufs?.let { return it }
        val device = RenderSystem.getDevice()
        val usage = GpuBuffer.USAGE_UNIFORM or GpuBuffer.USAGE_COPY_DST
        val created = Array(8) { idx ->
            device.createBuffer({ "ba_world_bloom_ubo_$idx" }, usage, 16L)
        }
        uniformBufs = created
        return created
    }

    fun composite(entityOutlineTarget: RenderTarget?) {
        val hasGeom = geometryDirty
        val outlineView = if (EntityOutlines.hasGlow()) entityOutlineTarget?.colorTextureView else null
        val hasOutline = outlineView != null
        if (!hasGeom && !hasOutline) return
        if (failed) {
            geometryDirty = false
            return
        }

        try {
            val spread = maxOf(
                if (hasGeom) geomRadius else 0f,
                if (hasOutline) EntityOutlines.glowRadius() else 0f,
            ).coerceIn(0.5f, 3.0f)
            val intensity = maxOf(
                if (hasGeom) geomIntensity else 0f,
                if (hasOutline) EntityOutlines.glowIntensity() else 0f,
            ).coerceIn(0.2f, 3.0f)

            val mc = Minecraft.getInstance()
            val main = mc.gameRenderer.mainRenderTarget()
            val mainColor = main.colorTextureView ?: return
            val src = if (hasGeom) sourceTarget() else null
            val fullW = main.width.coerceAtLeast(1)
            val fullH = main.height.coerceAtLeast(1)
            ensurePyramid(fullW, fullH)

            val m1 = mip1 ?: return
            val m1s = mip1Scratch ?: return
            val m2 = mip2 ?: return
            val m3 = mip3 ?: return
            val m1View = m1.colorTextureView ?: return
            val m1sView = m1s.colorTextureView ?: return
            val m2View = m2.colorTextureView ?: return
            val m3View = m3.colorTextureView ?: return

            val encoder = RenderSystem.getDevice().createCommandEncoder()
            val sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR)
            val ubos = uniformBuffers()

            // Keep per-level tap spacing <= 1.25 texels; wider spread boosts deeper mip weights.
            val normSpread = ((spread - 0.5f) / 2.5f).coerceIn(0f, 1f)
            val stepScale = 0.70f + normSpread * 0.55f
            val wideWeight = 0.35f + normSpread * 0.85f
            val deepWeight = 0.18f + normSpread * 0.95f

            m1.colorTexture?.let { encoder.clearColorTexture(it, ZERO) }
            if (hasGeom) {
                src?.colorTextureView?.let { srcView ->
                    runPass(encoder, "ba_bloom_seed_geom", SEED_ADD_PIPELINE, m1View, srcView, sampler, ubos[0], 1f / fullW, 1f / fullH, 0f, 1.35f)
                }
            }
            if (outlineView != null) {
                runPass(encoder, "ba_bloom_seed_outline", SEED_ADD_PIPELINE, m1View, outlineView, sampler, ubos[1], 1f / fullW, 1f / fullH, 1f, 1.55f)
            }

            val tx1 = 1f / m1.width.toFloat()
            val ty1 = 1f / m1.height.toFloat()
            val tx2 = 1f / m2.width.toFloat()
            val ty2 = 1f / m2.height.toFloat()
            val tx3 = 1f / m3.width.toFloat()
            val ty3 = 1f / m3.height.toFloat()

            runPass(encoder, "ba_bloom_m1_blur", BLUR_REPLACE_PIPELINE, m1sView, m1View, sampler, ubos[2], tx1, ty1, stepScale, 1.0f)
            runPass(encoder, "ba_bloom_down_m2", BLUR_REPLACE_PIPELINE, m2View, m1sView, sampler, ubos[3], tx1, ty1, 1.0f, 1.05f)
            runPass(encoder, "ba_bloom_down_m3", BLUR_REPLACE_PIPELINE, m3View, m2View, sampler, ubos[4], tx2, ty2, 1.0f, 1.05f)

            runPass(encoder, "ba_bloom_up_m2", BLUR_ADD_PIPELINE, m2View, m3View, sampler, ubos[5], tx3, ty3, stepScale, deepWeight)
            runPass(encoder, "ba_bloom_up_m1", BLUR_ADD_PIPELINE, m1sView, m2View, sampler, ubos[6], tx2, ty2, stepScale, wideWeight)

            runPass(encoder, "ba_bloom_composite", COMPOSITE_PIPELINE, mainColor, m1sView, sampler, ubos[7], tx1, ty1, 1f, intensity * 0.65f)

            if (hasGeom) {
                src?.colorTexture?.let { encoder.clearColorTexture(it, ZERO) }
            }
        } catch (t: Throwable) {
            failed = true
            Log.main.error("World bloom post-process failed; disabling bloom for this session", t)
        } finally {
            geometryDirty = false
        }
    }

    private fun runPass(
        encoder: CommandEncoder,
        label: String,
        pipeline: RenderPipeline,
        dstColor: GpuTextureView,
        srcColor: GpuTextureView,
        sampler: GpuSampler,
        ubo: GpuBuffer,
        tx: Float,
        ty: Float,
        radius: Float,
        intensity: Float,
    ) {
        staging.clear()
        staging.putFloat(tx).putFloat(ty).putFloat(radius).putFloat(intensity).flip()
        encoder.writeToBuffer(ubo.slice(), staging)
        encoder.createRenderPass({ label }, dstColor, Optional.empty()).use { pass ->
            pass.setPipeline(pipeline)
            RenderSystem.bindDefaultUniforms(pass)
            pass.bindTexture("InSampler", srcColor, sampler)
            pass.setUniform("BloomParams", ubo)
            pass.draw(3, 1, 0, 0)
        }
    }
}
