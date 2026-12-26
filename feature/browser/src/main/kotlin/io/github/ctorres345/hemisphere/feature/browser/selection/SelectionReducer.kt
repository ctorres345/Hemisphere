package io.github.ctorres345.hemisphere.feature.browser.selection

import io.github.ctorres345.hemisphere.core.model.EntryKey
import io.github.ctorres345.hemisphere.core.model.Listing
import io.github.ctorres345.hemisphere.core.model.LocatedEntry
import io.github.ctorres345.hemisphere.feature.browser.BrowserUiState
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneId
import io.github.ctorres345.hemisphere.feature.browser.pane.TabState

/**
 * Pure: no I/O, no coroutines, no clock. A key the open folder does not list is ignored, and a row
 * Android keeps private is never selected ([meetsLocked] says when to tell the user).
 */
fun reduceSelection(
    tab: TabState,
    result: SelectionResult,
): TabState {
    val listed = tab.rows.map { it.path.key }
    val locked = tab.lockedRows()
    return when (result) {
        is SelectionResult.LongPressed -> {
            if (result.key !in listed || result.key in locked) return tab
            tab.copy(selection = tab.selection + (tab.rangeTo(result.key) - locked), selectionAnchor = result.key)
        }

        is SelectionResult.Toggled -> {
            when (result.key) {
                !in listed, in locked -> tab
                in tab.selection -> tab.copy(selection = tab.selection - result.key).withoutStaleAnchor()
                else -> tab.copy(selection = tab.selection + result.key, selectionAnchor = result.key)
            }
        }

        SelectionResult.SelectedAll -> {
            // Rows a refresh has not read yet stay selected.
            tab.copy(selection = tab.selection + (listed - locked))
        }

        SelectionResult.Cleared -> {
            tab.copy(selection = emptySet(), selectionAnchor = null)
        }
    }
}

/**
 * Drops selected keys [listing] no longer lists, such as a file deleted outside the app. Only a
 * complete listing without an error counts: a refresh emits the rows read so far, and a row not read
 * yet is not gone. A hidden file goes with any listing that leaves those out. During a search the selection is of its
 * results, which the folder's listing says nothing about.
 */
fun TabState.prunedTo(listing: Listing): TabState =
    when {
        !selecting || search != null -> {
            this
        }

        listing.complete && listing.error == null -> {
            withSelectionIn(listing.entries.map(::keyOf))
        }

        listing.showsHidden == false -> {
            withoutSelected(rows.filter { it.entry.isHidden })
        }

        else -> {
            this
        }
    }

/** This tab with only those of the rows [listed] selected that are. */
internal fun TabState.withSelectionIn(listed: List<EntryKey>): TabState =
    copy(selection = selection intersect listed.toHashSet()).withoutStaleAnchor()

/**
 * Whether [result], a press on this tab, reaches a row Android keeps private: the row pressed, or one
 * inside the range it selects. Select all leaves those rows out without a message (design-system §13).
 */
fun TabState.meetsLocked(result: SelectionResult): Boolean {
    val pressed =
        when (result) {
            is SelectionResult.LongPressed -> rangeTo(result.key)
            is SelectionResult.Toggled -> listOf(result.key)
            SelectionResult.SelectedAll, SelectionResult.Cleared -> return false
        }
    val locked = lockedRows()
    return pressed.any { it in locked }
}

/** This tab without the selected rows Android now keeps private, after a refresh changed the lock or the rows. */
fun TabState.withoutLocked(): TabState =
    if (selecting) copy(selection = selection - lockedRows()).withoutStaleAnchor() else this

/** The listed rows Android keeps private. */
private fun TabState.lockedRows(): Set<EntryKey> =
    if (lock.lockedChildren.isEmpty()) {
        emptySet()
    } else {
        listing.entries.filter(::isLocked).mapTo(HashSet(), ::keyOf)
    }

/** The rows a long-press on [key] takes in: from the anchor to it, whichever comes first, or only itself. */
private fun TabState.rangeTo(key: EntryKey): List<EntryKey> {
    val listed = rows.map { it.path.key }
    val from = listed.indexOf(selectionAnchor)
    val to = listed.indexOf(key)
    if (!selecting || from < 0 || to < 0) return listOf(key)
    return listed.subList(minOf(from, to), maxOf(from, to) + 1)
}

/** This tab with [items], and what a folder among them holds, no longer selected. */
internal fun TabState.withoutSelected(items: List<LocatedEntry>): TabState {
    val inside = if (search == null) emptyList() else rows.filter(FoldersAmong(items)::hold)
    return copy(selection = selection - (items + inside).mapTo(HashSet()) { it.path.key }).withoutStaleAnchor()
}

/** The anchor only names a selected row; with nothing selected there is none. */
internal fun TabState.withoutStaleAnchor(): TabState =
    if (selectionAnchor != null && selectionAnchor !in selection) copy(selectionAnchor = null) else this

/** This state with [items] no longer selected in [pane]: in all its tabs, as the user may have gone to another. */
internal fun BrowserUiState.withoutSelected(
    pane: PaneId,
    items: List<LocatedEntry>,
): BrowserUiState {
    val shown = panes[pane] ?: return this
    return copy(panes = panes + (pane to shown.copy(tabs = shown.tabs.map { it.withoutSelected(items) })))
}
