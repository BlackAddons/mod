package org.blackaddons.platform.compat

import com.mojang.blaze3d.systems.RenderSystem
import net.minecraft.client.renderer.rendertype.PreparedRenderType
import net.minecraft.client.renderer.rendertype.RenderType
import org.joml.Matrix4f
import java.util.IdentityHashMap

object PreparedTextTypes {
    @JvmStatic
    var active = false

    private var epoch = 0
    private var cachedEpoch = -1
    private val modelView = Matrix4f()
    private val scissor = PreparedScissor()
    private val prepared = IdentityHashMap<RenderType, PreparedRenderType>()

    @JvmStatic
    fun invalidate() {
        epoch++
    }

    @JvmStatic
    fun cached(renderType: RenderType): PreparedRenderType? {
        val stack = RenderSystem.getModelViewStack()
        if (cachedEpoch != epoch || !modelView.equals(stack, 0f) || !scissor.matchesCurrent()) {
            prepared.clear()
            cachedEpoch = epoch
            modelView.set(stack)
            scissor.syncToCurrent()
            return null
        }
        return prepared[renderType]
    }

    @JvmStatic
    fun store(renderType: RenderType, preparedType: PreparedRenderType) {
        prepared[renderType] = preparedType
    }
}
