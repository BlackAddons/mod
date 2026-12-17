package org.blackaddons.core.theme

/**
 * Shared color-source choice for themed visuals (Custom Skybox, Menu Background, Keystrokes).
 * [label] is the persisted setting value; keep names stable.
 */
internal enum class PaletteMode(val label: String) {
    DEFAULT("Default"),
    THEME("Theme"),
    CUSTOM("Custom"),
    ;

    companion object {
        const val GROUP = "Colors"
        val labels: List<String> = entries.map(PaletteMode::label)

        fun of(value: String): PaletteMode = entries.firstOrNull { it.label == value } ?: DEFAULT
    }
}
