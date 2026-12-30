package org.blackaddons.platform.impl.world

import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

internal object EntityOutlines {
    private class Entry(
        val colors: Map<UUID, Int>,
        val glow: Boolean,
        val radius: Float,
        val intensity: Float,
    )

    private val byOwner = ConcurrentHashMap<Any, Entry>()

    @Volatile
    private var merged: Map<UUID, Int> = emptyMap()

    @Volatile
    private var anyGlow: Boolean = false

    @Volatile
    private var mergedGlowRadius: Float = 1.0f

    @Volatile
    private var mergedGlowIntensity: Float = 1.0f

    fun set(
        owner: Any,
        outlines: Map<UUID, Int>,
        glow: Boolean = false,
        glowRadius: Float = 1.0f,
        glowIntensity: Float = 1.0f,
    ) {
        if (outlines.isEmpty()) {
            if (byOwner.remove(owner) != null) rebuild()
            return
        }
        val copy = HashMap<UUID, Int>(outlines.size)
        for ((uuid, rgb) in outlines) {
            copy[uuid] = (rgb and 0xFFFFFF) or 0xFF000000.toInt()
        }
        byOwner[owner] = Entry(copy, glow, glowRadius, glowIntensity)
        rebuild()
    }

    fun clear(owner: Any) {
        if (byOwner.remove(owner) != null) rebuild()
    }

    fun colorFor(uuid: UUID): Int {
        val snapshot = merged
        if (snapshot.isEmpty()) return 0
        return snapshot[uuid] ?: 0
    }

    fun hasGlow(): Boolean = anyGlow

    fun glowRadius(): Float = mergedGlowRadius

    fun glowIntensity(): Float = mergedGlowIntensity

    @Synchronized
    private fun rebuild() {
        if (byOwner.isEmpty()) {
            merged = emptyMap()
            anyGlow = false
            mergedGlowRadius = 1.0f
            mergedGlowIntensity = 1.0f
            return
        }
        val out = HashMap<UUID, Int>()
        var glow = false
        var maxR = 0f
        var maxI = 0f
        for (entry in byOwner.values) {
            out.putAll(entry.colors)
            if (entry.glow && entry.colors.isNotEmpty()) {
                glow = true
                if (entry.radius > maxR) maxR = entry.radius
                if (entry.intensity > maxI) maxI = entry.intensity
            }
        }
        merged = out
        anyGlow = glow
        mergedGlowRadius = if (maxR > 0f) maxR else 1.0f
        mergedGlowIntensity = if (maxI > 0f) maxI else 1.0f
    }
}
