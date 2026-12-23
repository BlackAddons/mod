package org.blackaddons.core.ui

import org.blackaddons.api.util.spaceCaps
import org.blackaddons.api.util.stripFormatting

/** Button text from other mods, made fit to show. */
object MenuLabels {

    /* Key parts that say what the text is for and not what it says: "mymod.open_config.title". */
    private val KINDS = setOf("title", "name", "text", "label", "button", "message", "tooltip")

    /** The words in [text], or an empty string when it only has icon glyphs. */
    fun words(text: String): String {
        val plain = text.stripFormatting().filter { it.category != CharCategory.PRIVATE_USE }.trim()
        return if (plain.any(Char::isLetterOrDigit)) plain else ""
    }

    /**
     * True for text that was never meant to be read: a translation [key] with no translation, or a placeholder like
     * `<mymod_config>`. A dotted text without a key is left alone, since it may be a server address.
     */
    fun isRaw(text: String, key: String?): Boolean =
        text == key || (text.length > 2 && text.startsWith('<') && text.endsWith('>') && ' ' !in text)

    /** `mymod.gui.open_config.title` -> `Open Config`. */
    fun fromRaw(raw: String): String {
        val parts = raw.trim('<', '>').split('.', ':', '/').filter { it.isNotEmpty() }
        val name = parts.lastOrNull { it !in KINDS } ?: parts.lastOrNull() ?: return raw
        return name.spaceCaps().split(' ', '-').filter { it.isNotEmpty() }
            .joinToString(" ") { word -> word.replaceFirstChar { it.uppercase() } }
    }
}
