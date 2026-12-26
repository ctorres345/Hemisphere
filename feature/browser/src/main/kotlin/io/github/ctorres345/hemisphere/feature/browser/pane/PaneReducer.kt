package io.github.ctorres345.hemisphere.feature.browser.pane

import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.Listing
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.model.storage
import io.github.ctorres345.hemisphere.feature.browser.search.SearchState
import io.github.ctorres345.hemisphere.feature.browser.search.keptOn
import io.github.ctorres345.hemisphere.feature.browser.search.reduceSearch
import io.github.ctorres345.hemisphere.feature.browser.selection.prunedTo
import io.github.ctorres345.hemisphere.feature.browser.selection.reduceSelection
import io.github.ctorres345.hemisphere.feature.browser.selection.withoutLocked
import io.github.ctorres345.hemisphere.feature.browser.selection.withoutStaleAnchor
import io.github.ctorres345.hemisphere.feature.browser.tabs.reduceTabs

/**
 * The one reducer for a pane, shared by both panes (architecture §6.1). Pure: no I/O, no coroutines,
 * no clock. A result applies to the tab shown, but for volumes and archives that went, which concern every tab.
 */
fun reducePane(
    pane: PaneState,
    result: PaneResult,
): PaneState =
    when (result) {
        is PaneResult.Tab -> reduceTabs(pane, result.result)
        is PaneResult.VolumesChanged -> pane.withTabsOn(result.home) { it.storage in result.readable }
        is PaneResult.ArchiveGone -> pane.withTabsOn(result.home) { it != result.volume }
        else -> pane.withTab(reduceTab(pane.tab, result))
    }

private fun reduceTab(
    tab: TabState,
    result: PaneResult,
): TabState =
    when (result) {
        is PaneResult.Opened -> {
            val backStack = tab.backStack.pushed(result.folder)
            val left = tab.leftAt(result.leaving)
            val searches = left.searches.movedDown(by = tab.backStack.size + 1 - backStack.size)
            left.startingOver(backStack, searches).copy(reveal = result.reveal)
        }

        PaneResult.WentBack -> {
            tab.wentBack()
        }

        is PaneResult.ListingStarted -> {
            tab.startedOn(result)
        }

        is PaneResult.ListingChanged -> {
            // A late emission from a folder already left never wins (templates/screen.md).
            if (result.folder != tab.folder) {
                tab
            } else {
                tab.prunedTo(result.listing).copy(listing = result.listing).withoutLocked()
            }
        }

        is PaneResult.Counted -> {
            tab.counted(result)
        }

        is PaneResult.Revealed -> {
            if (tab.reveal == result.name) tab.copy(reveal = null) else tab
        }

        is PaneResult.Selection -> {
            reduceSelection(tab, result.result)
        }

        is PaneResult.Search -> {
            reduceSearch(tab, result.result)
        }

        // They change the pane, not one tab.
        is PaneResult.Tab, is PaneResult.VolumesChanged, is PaneResult.ArchiveGone -> {
            tab
        }
    }

/** The tab with [place] saved as where the user is in its rows: the search's results, else the folder's own. */
internal fun TabState.leftAt(place: ScrollAnchor?): TabState =
    search?.let { withSearch(it.copy(anchor = place)) } ?: copy(anchors = anchors.with(folder, place))

private fun TabState.wentBack(): TabState {
    if (backStack.size == 1) return this
    val next = backStack.popped()
    return startingOver(next, searches - backStack.lastIndex)
}

/** This tab on another history, with nothing yet of the folder that is open there. */
private fun TabState.startingOver(
    backStack: List<FsPath>,
    searches: Map<Int, SearchState>,
) = TabState(backStack, anchors.keptFor(backStack), searches = searches, id = id)

/** The searches after [by] folders dropped off the bottom of the stack. */
private fun Map<Int, SearchState>.movedDown(by: Int): Map<Int, SearchState> =
    if (by == 0) this else mapKeys { (level, _) -> level - by }.filterKeys { it >= 0 }

/** The tab while its folder is read. A start for a folder already left is ignored. */
private fun TabState.startedOn(start: PaneResult.ListingStarted): TabState =
    when {
        start.folder != folder -> {
            this
        }

        // Android keeps it private: nothing to read, so the listing is done and empty, and no row
        // stays selected.
        start.lock.locked -> {
            copy(
                lock = start.lock,
                listing = Listing(emptyList(), complete = true),
                selection = emptySet(),
                selectionAnchor = null,
            )
        }

        // A retry keeps the rows already shown, so the list does not flash empty.
        else -> {
            copy(lock = start.lock, listing = listing.copy(complete = false, error = null)).withoutLocked()
        }
    }

/** The tab with a folder's item count, or without it when it can no longer be read. A late one is ignored. */
private fun TabState.counted(count: PaneResult.Counted): TabState =
    when {
        count.folder != folder -> this
        count.items == null -> copy(counts = counts - count.child)
        else -> copy(counts = counts + (count.child to count.items))
    }

private fun PaneState.withTabsOn(
    home: FsPath,
    isThere: (VolumeId) -> Boolean,
): PaneState = copy(tabs = tabs.map { it.keptOn(home, isThere) })

/**
 * The tab without the folders and the search results on volumes that are gone. The open folder stays as it is, or
 * [home] opens.
 */
private fun TabState.keptOn(
    home: FsPath,
    isThere: (VolumeId) -> Boolean,
): TabState {
    val levels = backStack.levelsOn(isThere)
    val found = searches.keptOn(isThere)
    if (levels.size == backStack.size && found == searches) return this
    val left = levels.map(backStack::get)
    val stays = isThere(folder.volume)
    val next = if (stays || left.lastOrNull() == home) left else left.pushed(home)
    val searches = found.mapKeys { (level, _) -> levels.indexOf(level) }.filterKeys { it >= 0 }
    return if (stays) {
        val selected = selection.filterTo(HashSet()) { isThere(it.volume) }
        val anchors = anchors.keptFor(next)
        copy(backStack = next, anchors = anchors, searches = searches, selection = selected).withoutStaleAnchor()
    } else {
        startingOver(next, searches)
    }
}
