package io.github.ctorres345.hemisphere.feature.browser.details

import io.github.ctorres345.hemisphere.core.domain.details.ChecksumMatch
import io.github.ctorres345.hemisphere.core.domain.details.ChecksumProgress
import io.github.ctorres345.hemisphere.core.domain.details.ItemsTotal
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FileFacts
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.LocatedEntry
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneId
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneIntent
import io.github.ctorres345.hemisphere.feature.browser.pane.TabState
import io.github.ctorres345.hemisphere.feature.browser.selection.SelectionAction
import io.github.ctorres345.hemisphere.feature.browser.selection.actionTarget

/**
 * What the details sheet shows about [items], which [pane] shows while it has [folder] open.
 *
 * [total] is what they hold, counted while the sheet is open; null for one file, which has its size, and until the
 * count starts. [facts] are what one file says itself, null until they are read or when it says nothing.
 * [checksums] is null until the user asks for them, and [expected] what the user typed to compare them with.
 */
data class Details(
    val pane: PaneId,
    val folder: FsPath,
    val items: List<LocatedEntry>,
    val total: ItemsTotal? = null,
    val facts: FileFacts? = null,
    val checksums: ChecksumProgress? = null,
    val expected: String = "",
) {
    init {
        require(items.isNotEmpty()) { "details are of at least one entry" }
    }

    /** The one file these are the details of, or null for a folder or several rows. */
    val file: LocatedEntry? get() = items.singleOrNull()?.takeIf { it.entry.kind == Entry.Kind.File }

    /** What came of comparing with [expected]; null while there is nothing to compare. */
    val match: ChecksumMatch? get() = (checksums as? ChecksumProgress.Done)?.checksums?.compareWith(expected)
}

/** What the user can do in the details sheet. Wrapped in `BrowserIntent.ShowDetails`. */
sealed interface DetailsIntent {
    data object ReadChecksums : DetailsIntent

    data object StopReading : DetailsIntent

    /** The user typed or pasted [expected] to compare the checksums with. */
    data class Compare(
        val expected: String,
    ) : DetailsIntent

    data object Close : DetailsIntent
}

/** What can change the details sheet. Wrapped in `BrowserResult.ShowDetails`. */
sealed interface DetailsResult {
    data class Opened(
        val details: Details,
    ) : DetailsResult

    data class Counted(
        val total: ItemsTotal,
    ) : DetailsResult

    data class FactsRead(
        val facts: FileFacts?,
    ) : DetailsResult

    /** The checksums are as far as [progress]; null when the user stopped the read. */
    data class ChecksumsRead(
        val progress: ChecksumProgress?,
    ) : DetailsResult

    data class ComparedWith(
        val expected: String,
    ) : DetailsResult

    data object Closed : DetailsResult
}

/** The details [intent] asks for in this tab of [pane]. Null for others, or a tap to drop ([actionTarget]). */
internal fun TabState.detailsFor(
    pane: PaneId,
    intent: PaneIntent,
): Details? {
    val act = (intent as? PaneIntent.Act)?.takeIf { it.action == SelectionAction.Details }
    return act?.let(::actionTarget)?.let { Details(pane, it.folder, it.items) }
}
