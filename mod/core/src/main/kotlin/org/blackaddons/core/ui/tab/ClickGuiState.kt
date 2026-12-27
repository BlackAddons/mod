package org.blackaddons.core.ui.tab

import org.blackaddons.api.feature.Feature
import org.blackaddons.api.feature.FeatureCategory

/**
 * What the ClickGUI showed last, so reopening it (also after a sidebar screen like the HUD editor) lands there again.
 * Lives until the game restarts. Search results don't write here.
 */
internal object ClickGuiState {

    /** [ContentTab.id] of the selected tab. */
    var tab: String? = null
    val scroll = mutableMapOf<FeatureCategory, Float>()
    private val collapsed = mutableMapOf<FeatureCategory, MutableSet<String>>()
    private val rows = mutableMapOf<Feature, RowState>()

    /** Section ids. */
    fun collapsedIn(category: FeatureCategory): MutableSet<String> = collapsed.getOrPut(category) { mutableSetOf() }

    fun row(feature: Feature): RowState = rows.getOrPut(feature) { RowState() }

    fun tabIndex(tabs: List<Tab>): Int? = tabs.indexOfFirst { it is ContentTab && it.id == tab }.takeIf { it >= 0 }

    /** Drops cached state for dynamically unregistered addon categories/features so their classloader can be GC'd. */
    fun forget(categories: Collection<FeatureCategory>, features: Collection<Feature>) {
        categories.forEach {
            scroll.remove(it)
            collapsed.remove(it)
        }
        features.forEach(rows::remove)
    }

    /** In place, because an open ClickGUI holds these sets and animates to the cleared state. */
    fun clear() {
        tab = null
        scroll.clear()
        collapsed.values.forEach(MutableSet<String>::clear)
        rows.values.forEach {
            it.expanded = false
            it.groups.clear()
        }
    }
}

internal class RowState {
    var expanded = false

    /** Open setting groups. */
    val groups = mutableSetOf<String>()
}
