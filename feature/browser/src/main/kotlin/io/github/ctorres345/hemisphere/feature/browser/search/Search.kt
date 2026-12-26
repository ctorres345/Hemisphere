package io.github.ctorres345.hemisphere.feature.browser.search

import io.github.ctorres345.hemisphere.core.domain.files.NameQuery
import io.github.ctorres345.hemisphere.core.domain.files.SearchResults
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.LocatedEntry
import io.github.ctorres345.hemisphere.feature.browser.pane.ScrollAnchor

/**
 * A search in a tab's open folder, or on every storage with [everywhere]. Its [results] take the place of the folder's
 * rows. It is [running] until every folder was looked into, and [limited] when it stopped at the most it shows.
 * [outdated] results are those of the search before that still fit: they stay until as many are found again, so that
 * the list does not flash empty.
 *
 * [anchor] is where the user was in the results when they opened one, for when they come back.
 */
data class SearchState(
    val text: String = "",
    val everywhere: Boolean = false,
    val results: List<LocatedEntry> = emptyList(),
    val running: Boolean = false,
    val limited: Boolean = false,
    val outdated: Boolean = false,
    val anchor: ScrollAnchor? = null,
) {
    val query = NameQuery(text)

    /** Whether [other] looks for the same names in the same place. */
    fun asksAs(other: SearchState): Boolean = query.findsAs(other.query) && everywhere == other.everywhere
}

/** What the user can do in a search. Wrapped in `PaneIntent.Search`; Back closes it. */
sealed interface SearchIntent {
    /** Search [from]. Dropped unless it is still the open folder. [leaving] is where the user was in its rows. */
    data class Open(
        val from: FsPath,
        val leaving: ScrollAnchor? = null,
    ) : SearchIntent

    /** The field now holds [text]. */
    data class Type(
        val text: String,
    ) : SearchIntent

    /** Search every storage, or only the open folder again. */
    data class Widen(
        val everywhere: Boolean,
    ) : SearchIntent
}

/** What can change a tab's search. Wrapped in `PaneResult.Search`. */
sealed interface SearchResult {
    data class Opened(
        val leaving: ScrollAnchor?,
    ) : SearchResult

    data class Typed(
        val text: String,
    ) : SearchResult

    data class Widened(
        val everywhere: Boolean,
    ) : SearchResult

    /** The search runs again, as after the user comes back to it. The results stay until it ends. */
    data object Started : SearchResult

    /** The folder's own rows show again, with none selected. */
    data object Closed : SearchResult

    /** What [search] in [folder] has found so far. Dropped if the user searches for something else by now. */
    data class Found(
        val folder: FsPath,
        val search: SearchState,
        val results: SearchResults,
    ) : SearchResult
}
