package org.blackaddons.platform.impl.world

import org.blackaddons.api.world.SkyStyle
import org.blackaddons.platform.compat.GpuBuffer
import org.blackaddons.platform.compat.GpuTextureView
import org.blackaddons.platform.compat.RenderPipeline
import java.util.EnumMap

/*
 * One full-screen triangle in place of the overworld sky, drawn over its style's bakes. Everything is lazy, because all
 * of it needs the GPU device.
 */
internal object CustomSkyRenderer {

    private val pipelines = EnumMap<SkyStyle, RenderPipeline>(SkyStyle::class.java)
    private val baked = HashMap<SkyBake, GpuTextureView>()
    private val uboLazy = lazy { newSkyUniforms(SkyReplacement.UBO_SIZE) }
    private val ubo by uboLazy
    private var mainPassBuffer: GpuBuffer? = null

    /* Rotated before the next write rather than after the draw: 26.4 draws inside an open pass, where no fence goes. */
    private var rotatePending = false
    private var prepared: Frame? = null

    private class Frame(val pipeline: RenderPipeline, val buffer: GpuBuffer, val bakes: List<Pair<SkyBake, GpuTextureView>>)

    @JvmStatic
    fun draw() {
        prepare()
        drawPrepared()
    }

    /** Writes the next [drawPrepared]'s uniforms and bakes ahead: 26.4's sky pass is already open when it draws. */
    @JvmStatic
    fun prepare() {
        prepared = frame()
    }

    /** Draws what [prepare] wrote. It never maps or fences, so it is safe inside an open pass. */
    @JvmStatic
    fun drawPrepared() {
        val frame = prepared ?: return
        prepared = null
        drawSkyPass(frame.pipeline, frame.buffer, frame.bakes)
    }

    private fun frame(): Frame? {
        val style = SkyReplacement.style ?: return null
        val viewPass = EntityView.rendering
        if (!viewPass && rotatePending) {
            ubo.rotate()
            rotatePending = false
        }
        val buffer = if (viewPass) mainPassBuffer ?: return null else ubo.currentBuffer()
        if (!viewPass && !writeSkyUniforms(buffer)) return null
        val bakes = style.bakes.map { it to baked.getOrPut(it) { renderSkyBake(it) } }
        if (!viewPass) {
            mainPassBuffer = buffer
            rotatePending = true
        }
        return Frame(pipelines.getOrPut(style) { newSkyPipeline(style) }, buffer, bakes)
    }

    fun close() {
        baked.values.forEach { it.close(); it.texture().close() }
        baked.clear()
        if (uboLazy.isInitialized()) ubo.close()
        mainPassBuffer = null
        rotatePending = false
        prepared = null
    }
}
