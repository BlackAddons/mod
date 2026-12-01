package org.blackaddons.core.commands

import org.blackaddons.api.chat.ChatMessage
import org.blackaddons.api.commands.ArgType
import org.blackaddons.api.commands.CommandBuilder
import org.blackaddons.api.commands.CommandContext
import org.blackaddons.api.commands.subcommands
import org.blackaddons.api.util.I18n
import org.blackaddons.core.chat.Brand
import org.blackaddons.core.chat.brand
import org.blackaddons.core.features.impl.visual.fme.*
import org.blackaddons.core.ui.screen.fme.FmeScreen

/**
 * `/blackaddons fme` and its `/fme` alias: the editor, Edit Mode, history and the selection edits (Fill, Replace,
 * Flood fill, Restore, Copy and Paste).
 */
internal fun CommandBuilder.registerFmeBranches() {
    execute { openLater { FmeScreen.open() } }

    subcommand("toggle") {
        execute { reply("Legit FME ${if (Fme.toggleEnabled()) "enabled" else "disabled"}.") }
    }
    subcommand("on") {
        execute {
            Fme.setEnabled(true)
            reply("Legit FME enabled.")
        }
    }
    subcommand("off") {
        execute {
            Fme.setEnabled(false)
            reply("Legit FME disabled.")
        }
    }
    subcommands("em", "edit", "editmode") {
        execute { reply("Legit FME edit mode ${if (Fme.toggleEditMode()) "enabled" else "disabled"}.") }
    }
    subcommand("undo") {
        execute { reply(if (Fme.undo()) "Undid the last FME edit." else "Nothing to undo.") }
    }
    subcommand("redo") {
        execute { reply(if (Fme.redo()) "Redid the last FME edit." else "Nothing to redo.") }
    }
    subcommand("clear") {
        execute {
            val count = Fme.clearReplacements()
            reply(if (count == 0) "No FME edits to clear." else "Cleared $count FME edit${if (count == 1) "" else "s"}.")
        }
    }

    registerSelectionBranches()
}

private fun CommandBuilder.registerSelectionBranches() {
    subcommand("menu") { execute { Fme.openSelectionMenu() } }
    subcommand("pos1") { execute { Fme.setCorner(first = true, Fme.lookedAtBlock()) } }
    subcommand("pos2") { execute { Fme.setCorner(first = false, Fme.lookedAtBlock()) } }
    subcommands("desel", "deselect") {
        execute {
            Fme.clearSelection()
            ok(tr("cmd_deselected", "Selection cleared."))
        }
    }
    subcommand("fill") { mixArg { Fme.fillSelection(it) } }
    subcommand("replace") {
        arg("blocks", ArgType.GreedyStrArg) {
            suggests(::blockSuggestions)
            execute {
                val text = str("blocks").trim()
                val block = text.substringBefore(' ')
                val mix = text.substringAfter(' ', "").trim()
                if (mix.isEmpty()) {
                    fail(tr("cmd_replace_usage", "Use /fme replace <block> <mix>, e.g. /fme replace stone 60%andesite granite."))
                    return@execute
                }
                val source = Fme.blockOrNull(block) ?: return@execute
                val pattern = Fme.patternOrNull(mix) ?: return@execute
                Fme.replaceInSelection(source, pattern)
            }
        }
    }
    subcommand("flood") {
        mixArg { pattern ->
            val start = Fme.lookedAtRealBlock()?.pos
            if (start == null) fail(tr("fill_no_target", "Look at a real block to fill from.")) else Fme.floodFill(start, pattern)
        }
    }
    subcommand("restore") { execute { Fme.restoreSelection() } }
    subcommand("copy") { execute { Fme.copySelection() } }
    subcommand("paste") { execute { Fme.pasteAtSelection() } }
    subcommand("rotate") {
        execute { Fme.rotateClipboard(1) }
        arg("degrees", ArgType.IntArg()) {
            suggests { listOf("90", "180", "270") }
            execute {
                val degrees = int("degrees")
                if (degrees % 90 != 0) fail(tr("cmd_rotate_usage", "Turn by a multiple of 90 degrees.")) else Fme.rotateClipboard(degrees / 90)
            }
        }
    }
    subcommands("mirror", "flip") { execute { Fme.mirrorClipboard() } }
}

private fun CommandBuilder.mixArg(run: CommandContext.(FmePattern) -> Unit) {
    arg("mix", ArgType.GreedyStrArg) {
        suggests(::blockSuggestions)
        execute { Fme.patternOrNull(str("mix"))?.let { run(it) } }
    }
}

/** The selected block and favorites; Brigadier only completes the first word of a greedy argument. */
private fun blockSuggestions(): List<String> = buildList {
    add(Fme.selectedBlockId().removePrefix("minecraft:"))
    Fme.favoriteBlockIds().mapTo(this) { it.removePrefix("minecraft:") }
}.distinct()

private fun CommandContext.ok(text: String) = reply(ChatMessage.build {
    brand()
    append(text, Brand.OK)
})

private fun CommandContext.fail(text: String) = reply(ChatMessage.build {
    brand()
    append(text, Brand.FAIL)
})

private val tr = I18n.scope("blackaddons.fme")
