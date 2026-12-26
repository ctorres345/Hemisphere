package io.github.ctorres345.hemisphere.feature.browser.search

import io.github.ctorres345.hemisphere.core.model.LocatedEntry
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.model.isAtOrInside
import io.github.ctorres345.hemisphere.core.model.storage
import io.github.ctorres345.hemisphere.feature.browser.BrowserUiState
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneId
import io.github.ctorres345.hemisphere.feature.browser.pane.TabState
import io.github.ctorres345.hemisphere.feature.browser.pane.with
import io.github.ctorres345.hemisphere.feature.browser.selection.selecting
import io.github.ctorres345.hemisphere.feature.browser.selection.withSelectionIn

/** Pure: no I/O, no coroutines, no clock. */
internal fun reduceSearch(
    tab: TabState,
    result: SearchResult,
): TabState {
    val search = tab.search
    return when {
        result is SearchResult.Opened -> {
            if (search == null) tab.withSearchOpened(result) else tab
        }

        search == null -> {
            tab
        }

        result == SearchResult.Closed -> {
            tab.withSearch(null).copy(selection = emptySet(), selectionAnchor = null)
        }

        else -> {
            val next = tab.withSearch(search.changedBy(result, tab))
            // Results still to come may be selected ones that were found before.
            val isPartial = result is SearchResult.Found && !next.isComplete
            if (next.selecting && !isPartial) next.withSelectionIn(next.rows.map { it.path.key }) else next
        }
    }
}

private fun TabState.withSearchOpened(result: SearchResult.Opened): TabState =
    copy(
        anchors = anchors.with(folder, result.leaving),
        selection = emptySet(),
        selectionAnchor = null,
        reveal = null,
    ).withSearch(SearchState())

private fun SearchState.changedBy(
    result: SearchResult,
    tab: TabState,
): SearchState =
    when (result) {
        is SearchResult.Opened, SearchResult.Closed -> {
            this
        }

        is SearchResult.Typed -> {
            val typed = copy(text = result.text)
            if (typed.asksAs(this)) typed else typed.narrowed { query.matches(it.entry.name) }
        }

        is SearchResult.Widened -> {
            copy(everywhere = result.everywhere).narrowed { everywhere || it.isBelow(tab) }
        }

        SearchResult.Started -> {
            copy(running = true, outdated = true)
        }

        is SearchResult.Found -> {
            if (result.folder == tab.folder && asksAs(result.search)) with(result) else this
        }
    }

private fun SearchState.narrowed(fits: SearchState.(LocatedEntry) -> Boolean): SearchState =
    copy(
        results = results.filter { fits(it) },
        running = !query.isBlank,
        limited = false,
        outdated = true,
        anchor = null,
    )

private fun LocatedEntry.isBelow(tab: TabState) = folder.isAtOrInside(tab.folder)

private fun SearchState.with(result: SearchResult.Found): SearchState =
    result.results.run {
        if (outdated && !complete && found.size < this@with.results.size) {
            this@with
        } else {
            copy(results = found, running = !complete, limited = limited, outdated = false)
        }
    }

/** These searches without the results whose volume is not there any more. */
internal fun Map<Int, SearchState>.keptOn(isThere: (VolumeId) -> Boolean): Map<Int, SearchState> =
    mapValues { (_, search) ->
        search.copy(results = search.results.filter { isThere(it.folder.volume) })
    }

/** Whether the search [pane] shows, on screen, has results on a volume that [isGone]. */
internal fun BrowserUiState.showsResultsOn(
    pane: PaneId,
    isGone: (VolumeId) -> Boolean,
): Boolean =
    pane in shownPanes &&
        panes[pane]
            ?.tab
            ?.search
            ?.results
            .orEmpty()
            .any { isGone(it.folder.storage) }
