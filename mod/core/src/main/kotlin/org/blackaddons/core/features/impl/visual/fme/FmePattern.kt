package org.blackaddons.core.features.impl.visual.fme

import org.blackaddons.api.world.BlockStateProperty
import java.util.Locale
import kotlin.math.abs

/** [weight] is a percent of the area. */
internal data class FmePatternEntry(val blockId: String, val properties: Map<String, String> = emptyMap(), val weight: Double = FmePattern.FULL)

/**
 * A mix: each entry covers its percent of the cells, and whatever the percents leave keeps the real block. Picked per
 * position by a hash of the stored coordinates and [seed], so a redraw never reshuffles it and every copy of a room
 * looks the same.
 */
internal data class FmePattern(val entries: List<FmePatternEntry>, val seed: Long = 0L) {
    init {
        require(entries.isNotEmpty()) { "Empty pattern" }
    }

    val covered: Double get() = entries.sumOf(FmePatternEntry::weight)

    /** One block over every cell, which is a plain edit. */
    val isPlain: Boolean get() = entries.size == 1 && covered >= FULL - EPSILON

    /** The entry for this cell, or [KEEP] when the real block shows. */
    fun pickIndex(x: Int, y: Int, z: Int): Int {
        if (isPlain) return 0
        val roll = unitHash(x, y, z, seed) * FULL
        var sum = 0.0
        entries.forEachIndexed { index, entry ->
            sum += entry.weight
            if (roll < sum) return index
        }
        return KEEP
    }

    fun mapEntries(change: (FmePatternEntry) -> FmePatternEntry): FmePattern = copy(entries = entries.map(change))

    /** Round trips through [parseFmePattern]. */
    fun format(): String {
        val equalShares = covered >= FULL - EPSILON && entries.all { abs(it.weight - FULL / entries.size) < EPSILON }
        return entries.joinToString(" ") { entry ->
            buildString {
                if (!equalShares) append(formatWeight(entry.weight)).append('%')
                append(entry.blockId.removePrefix("minecraft:"))
                if (entry.properties.isNotEmpty()) append('[').append(formatFmeState(entry.properties)).append(']')
            }
        }
    }

    companion object {
        const val KEEP = -1
        const val FULL = 100.0
        private const val EPSILON = 1e-6

        fun single(blockId: String, properties: Map<String, String> = emptyMap()) =
            FmePattern(listOf(FmePatternEntry(blockId, properties)))

        private fun formatWeight(weight: Double): String =
            if (weight == Math.rint(weight)) weight.toLong().toString() else "%.2f".format(Locale.ROOT, weight).trimEnd('0').trimEnd('.')

        /** Splitmix64 finalizer over the packed position, mapped to 0 until 1. */
        internal fun unitHash(x: Int, y: Int, z: Int, seed: Long): Double {
            var h = seed + x * -0x61c8864680b583ebL + y * 0x632BE59BD9B4E019L + z * -0x4b47d5b1f5f4ac9bL
            h = (h xor (h ushr 30)) * -0x40a7b892e31b1a47L
            h = (h xor (h ushr 27)) * -0x6b2fb644ecceee15L
            h = h xor (h ushr 31)
            return (h ushr 11) * (1.0 / (1L shl 53))
        }
    }
}

/**
 * Percents for a mix where [given] holds each entry's own percent or null. Null entries share what is left of 100
 * equally; null when the given ones pass 100, or reach it while some entry still has none.
 */
internal fun fmeMixWeights(given: List<Double?>): List<Double>? {
    val sum = given.sumOf { it ?: 0.0 }
    val open = given.count { it == null }
    if (sum > FmePattern.FULL + 1e-6 || (open > 0 && sum >= FmePattern.FULL)) return null
    val share = if (open == 0) 0.0 else (FmePattern.FULL - sum) / open
    return given.map { it ?: share }
}

internal enum class FmeParseProblem { EMPTY, UNKNOWN_BLOCK, BAD_WEIGHT, BAD_STATE, OVER_100 }

internal sealed class FmeParsed<out T> {
    data class Ok<T>(val value: T) : FmeParsed<T>()
    data class Error(val problem: FmeParseProblem, val token: String = "") : FmeParsed<Nothing>()
}

internal class FmeBlockLookup(val isKnown: (String) -> Boolean, val states: (String) -> List<BlockStateProperty>)

/** `glass stone` (half each), `10%glass 20%stone` (the other 70% stay real), states as `oak_stairs[facing=north]`. */
internal fun parseFmePattern(text: String, lookup: FmeBlockLookup, seed: Long = 0L): FmeParsed<FmePattern> {
    val tokens = splitFmeTokens(text)
    if (tokens.isEmpty()) return FmeParsed.Error(FmeParseProblem.EMPTY)
    val given = ArrayList<Double?>(tokens.size)
    val entries = ArrayList<FmePatternEntry>(tokens.size)
    for (token in tokens) {
        val percent = token.indexOf('%').takeIf { it >= 0 && '[' !in token.substring(0, it) }
        val weight = percent?.let { token.substring(0, it).toDoubleOrNull()?.takeIf { w -> w > 0.0 && w <= FmePattern.FULL } }
        if (percent != null && weight == null) return FmeParsed.Error(FmeParseProblem.BAD_WEIGHT, token)
        when (val block = parseFmeBlock(if (percent == null) token else token.substring(percent + 1), lookup)) {
            is FmeParsed.Ok -> entries += block.value
            is FmeParsed.Error -> return block
        }
        given += weight
    }
    val weights = fmeMixWeights(given) ?: return FmeParsed.Error(FmeParseProblem.OVER_100, text.trim())
    return FmeParsed.Ok(FmePattern(entries.mapIndexed { index, entry -> entry.copy(weight = weights[index]) }, seed))
}

/** One block with optional states, e.g. Replace's source. */
internal fun parseFmeBlock(text: String, lookup: FmeBlockLookup): FmeParsed<FmePatternEntry> {
    val bracket = text.indexOf('[')
    val name = (if (bracket < 0) text else text.substring(0, bracket)).trim().lowercase()
    if (name.isEmpty()) return FmeParsed.Error(FmeParseProblem.EMPTY)
    val id = if (':' in name) name else "minecraft:$name"
    if (!isValidFmeBlockId(id) || !lookup.isKnown(id)) return FmeParsed.Error(FmeParseProblem.UNKNOWN_BLOCK, name)
    if (bracket < 0) return FmeParsed.Ok(FmePatternEntry(id))
    if (!text.trimEnd().endsWith(']')) return FmeParsed.Error(FmeParseProblem.BAD_STATE, text)
    val stateText = text.substring(bracket + 1, text.trimEnd().length - 1)
    val known = lookup.states(id).associateBy(BlockStateProperty::name)
    val properties = LinkedHashMap<String, String>()
    for (pair in stateText.split(',').map(String::trim).filter(String::isNotEmpty)) {
        val key = pair.substringBefore('=', "").trim().lowercase()
        val value = pair.substringAfter('=', "").trim().lowercase()
        val property = known[key]
        if (property == null || value !in property.values) return FmeParsed.Error(FmeParseProblem.BAD_STATE, pair)
        properties[key] = value
    }
    return FmeParsed.Ok(FmePatternEntry(id, properties))
}

/** Whether a real block is [entry]: same block, and every state [entry] names. */
internal fun FmePatternEntry.matches(blockId: String, properties: Map<String, String>): Boolean =
    this.blockId == blockId && this.properties.all { (name, value) -> properties[name] == value }

/** Splits on spaces and commas outside `[...]`; blanks are dropped. */
internal fun splitFmeTokens(text: String): List<String> {
    val tokens = ArrayList<String>()
    val current = StringBuilder()
    var depth = 0
    for (char in text) {
        when {
            char == '[' -> depth++
            char == ']' -> depth = (depth - 1).coerceAtLeast(0)
        }
        if ((char == ',' || char.isWhitespace()) && depth == 0) {
            if (current.isNotEmpty()) tokens += current.toString()
            current.clear()
        } else if (!char.isWhitespace()) {
            current.append(char)
        }
    }
    if (current.isNotEmpty()) tokens += current.toString()
    return tokens
}

internal const val FME_AIR = "minecraft:air"
