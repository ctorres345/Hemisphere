package io.github.ctorres345.hemisphere.feature.browser.selection

import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneIntent
import io.github.ctorres345.hemisphere.feature.browser.pane.TabState

/** What one [PaneIntent.Act] runs on: [action] on [entries], rows of [folder]'s listing, in listing order. */
data class ActionTarget(
    val action: SelectionAction,
    val folder: FsPath,
    val entries: List<Entry>,
)

/**
 * The rows [intent] acts on, or null when it must be dropped: it came from a folder this tab has left
 * (a tap queued before Back or a refresh), its row is no longer listed, or a selected row is not listed
 * yet. A row's menu acts on its [PaneIntent.Act.entry] alone; the action bar acts on the selection.
 */
fun TabState.actionTarget(intent: PaneIntent.Act): ActionTarget? {
    if (intent.from != folder) return null
    val listed = listing.entries.associateBy { keyOf(it) }
    val entries =
        when (val entry = intent.entry) {
            null -> {
                val selected = listed.filterKeys { it in selection }.values.toList()
                if (selected.size == selection.size) selected else emptyList()
            }

            else -> {
                listOfNotNull(listed[keyOf(entry)])
            }
        }
    return if (entries.isEmpty()) null else ActionTarget(intent.action, folder, entries)
}
