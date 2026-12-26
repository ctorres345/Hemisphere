package io.github.ctorres345.hemisphere.feature.browser.pane

import io.github.ctorres345.hemisphere.core.model.Listing
import io.github.ctorres345.hemisphere.feature.browser.search.SearchState
import io.github.ctorres345.hemisphere.feature.browser.search.keptOn
import io.github.ctorres345.hemisphere.feature.browser.search.reduceSearch
import io.github.ctorres345.hemisphere.feature.browser.selection.prunedTo
import io.github.ctorres345.hemisphere.feature.browser.selection.reduceSelection
import io.github.ctorres345.hemisphere.feature.browser.selection.withoutLocked
import io.github.ctorres345.hemisphere.feature.browser.selection.withoutStaleAnchor

/**
 * The one reducer for a pane, shared by both panes (architecture §6.1). Pure: no I/O, no coroutines,
 * no clock. Every result applies to the active tab.
 */
fun reducePane(
    pane: PaneState,
    result: PaneResult,
): PaneState = pane.withTab(reduceTab(pane.tab, result))

private fun reduceTab(
    tab: TabState,
    result: PaneResult,
): TabState =
    when (result) {
        is PaneResult.Opened -> {
            val backStack = tab.backStack.pushed(result.folder)
            val left = tab.leftAt(result.leaving)
            TabState(
                backStack = backStack,
                anchors = left.anchors.keptFor(backStack),
                reveal = result.reveal,
                searches = left.searches.movedDown(by = tab.backStack.size + 1 - backStack.size),
            )
        }

        PaneResult.WentBack -> {
            tab.wentBack()
        }

        is PaneResult.VolumesChanged -> {
            tab.keptOn(result)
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
    }

/** The tab with [place] saved as where the user is in its rows: the search's results, else the folder's own. */
private fun TabState.leftAt(place: ScrollAnchor?): TabState =
    search?.let { withSearch(it.copy(anchor = place)) } ?: copy(anchors = anchors.with(folder, place))

private fun TabState.wentBack(): TabState {
    if (backStack.size == 1) return this
    val next = backStack.popped()
    return TabState(next, anchors.keptFor(next), searches = searches - backStack.lastIndex)
}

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

/**
 * The tab without the folders and the search results on volumes that are gone. The open folder stays as it is, or home
 * opens.
 */
private fun TabState.keptOn(volumes: PaneResult.VolumesChanged): TabState {
    val levels = backStack.levelsOn(volumes.readable)
    val found = searches.keptOn(volumes.readable)
    if (levels.size == backStack.size && found == searches) return this
    val left = levels.map(backStack::get)
    val stays = folder.volume in volumes.readable
    val next = if (stays || left.lastOrNull() == volumes.home) left else left.pushed(volumes.home)
    val anchors = anchors.keptFor(next)
    val searches = found.mapKeys { (level, _) -> levels.indexOf(level) }.filterKeys { it >= 0 }
    return if (stays) {
        val selected = selection.filterTo(HashSet()) { it.volume in volumes.readable }
        copy(backStack = next, anchors = anchors, searches = searches, selection = selected).withoutStaleAnchor()
    } else {
        TabState(backStack = next, anchors = anchors, searches = searches)
    }
}
