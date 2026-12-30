package org.blackaddons.core.ui.screen.portable

import org.blackaddons.api.ui.screen.ShareModal
import org.blackaddons.api.ui.screen.UiManager
import org.blackaddons.core.config.portable.PortableImports

internal class PortableExportModal(
    title: String,
    headline: String,
    exported: String,
) : ShareModal(
    title = title,
    headline = headline,
    exported = exported,
    hint = PortableImports.tr("share_hint", "They import it from the same menu, or with /b import."),
    copyAgainLabel = { PortableImports.tr("copy_again", "Copy again") },
    copiedLabel = { PortableImports.tr("copied_mark", "Copied") },
    closeLabel = PortableImports.tr("close", "Close"),
) {
    companion object {
        fun share(label: String, exported: String, over: Boolean = false) {
            val modal = PortableExportModal(
                PortableImports.tr("share", "Share"),
                PortableImports.tr("shared", "%s is on your clipboard.", label),
                exported,
            )
            if (over) UiManager.overlay(modal) else UiManager.push(modal)
        }
    }
}
