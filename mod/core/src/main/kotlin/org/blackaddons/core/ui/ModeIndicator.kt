package org.blackaddons.core.ui

import org.blackaddons.api.ui.layout.LayoutBuilder
import org.blackaddons.api.ui.layout.LayoutNode
import org.blackaddons.api.ui.layout.background
import org.blackaddons.api.ui.layout.padded
import org.blackaddons.api.ui.layout.row
import org.blackaddons.api.ui.render.Render
import org.blackaddons.api.ui.theme.Theme
import org.blackaddons.api.ui.theme.Theme.withAlpha

/** The card an in-world mode shows under the crosshair, like FME Edit Mode or waypoint corner picking. */
internal fun modeIndicator(itemId: String? = null, lines: LayoutBuilder.() -> Unit): LayoutNode = row(spacing = ICON_GAP) {
    if (itemId != null) cell(ICON_SIZE, ICON_SIZE) { x, y -> Render.item(itemId, x, y, ICON_SIZE, ICON_SIZE, Theme.RADIUS_SMALL) }
    column(spacing = LINE_GAP, block = lines)
}.padded(PAD_X, PAD_Y).background(Theme.BACKGROUND.withAlpha(BACKGROUND_ALPHA), Theme.RADIUS_SMALL)

private const val ICON_SIZE = 20f
private const val ICON_GAP = 6f
private const val LINE_GAP = 2f
private const val PAD_X = 8f
private const val PAD_Y = 6f
private const val BACKGROUND_ALPHA = 205
