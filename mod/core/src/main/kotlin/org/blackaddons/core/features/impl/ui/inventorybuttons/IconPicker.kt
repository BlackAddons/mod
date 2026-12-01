package org.blackaddons.core.features.impl.ui.inventorybuttons

import org.blackaddons.api.ui.render.Render
import org.blackaddons.api.ui.screen.GridPicker
import org.blackaddons.api.util.I18n
import org.blackaddons.api.util.stripFormatting
import org.blackaddons.core.skyblock.SkyblockItems
import org.blackaddons.core.skyblock.rarityColor

private val tr = I18n.scope("blackaddons.inventory_buttons.picker")

/** The Skyblock item grid for a button icon, beside the editor card (sideLeft..sideRight, panel units). */
internal fun iconPicker(sideLeft: Float, sideRight: Float, top: Float, current: String, onPick: (String) -> Unit) = GridPicker(
    sideLeft, sideRight, top, current,
    searchHint = tr("search_hint", "Search by name or id"),
    noMatch = tr("no_match", "No items match"),
    status = { if (ButtonIcons.itemTableFailed) tr("failed", "Couldn't load the item list. Trying again...") else tr("loading", "Loading items...") },
    entries = ::pickerItems,
    drawIcon = { entry, x, y, size -> SkyblockItems.spec(entry.id)?.let { Render.itemSpec(it, x, y, size, size) } },
    onPick = onPick,
)

private var cachedItems: Pair<Boolean, List<GridPicker.Entry>>? = null

private fun pickerItems(): List<GridPicker.Entry>? {
    val rarity = InventoryButtons.pickerRarity.value
    cachedItems?.takeIf { it.first == rarity }?.let { return it.second }
    val ids = SkyblockItems.ids() ?: return null.also { ButtonIcons.requestItemTable() }
    return ids.map { id ->
        GridPicker.Entry(id, SkyblockItems.name(id)?.stripFormatting() ?: id, SkyblockItems.tier(id)?.takeIf { rarity }?.let(::rarityColor))
    }.sortedBy { it.name.lowercase() }.also { cachedItems = rarity to it }
}
