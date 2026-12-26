package io.github.ctorres345.hemisphere.feature.browser

import io.github.ctorres345.hemisphere.core.model.PaneLayout
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.model.storage
import io.github.ctorres345.hemisphere.feature.browser.bookmarks.reduceBookmarks
import io.github.ctorres345.hemisphere.feature.browser.clipboard.reduceClipboard
import io.github.ctorres345.hemisphere.feature.browser.delete.reduceDelete
import io.github.ctorres345.hemisphere.feature.browser.delete.withoutStaleDelete
import io.github.ctorres345.hemisphere.feature.browser.details.reduceDetails
import io.github.ctorres345.hemisphere.feature.browser.details.withoutStaleDetails
import io.github.ctorres345.hemisphere.feature.browser.extract.reduceExtract
import io.github.ctorres345.hemisphere.feature.browser.open.reduceOpenFile
import io.github.ctorres345.hemisphere.feature.browser.open.withoutStaleOpening
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneId
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneResult
import io.github.ctorres345.hemisphere.feature.browser.pane.reducePane
import io.github.ctorres345.hemisphere.feature.browser.password.reducePassword
import io.github.ctorres345.hemisphere.feature.browser.password.withPasswordAsked
import io.github.ctorres345.hemisphere.feature.browser.receive.reduceReceive
import io.github.ctorres345.hemisphere.feature.browser.rename.reduceNaming
import io.github.ctorres345.hemisphere.feature.browser.rename.withoutStaleNaming
import io.github.ctorres345.hemisphere.feature.browser.search.SearchResult
import io.github.ctorres345.hemisphere.feature.browser.search.showsResultsOn
import io.github.ctorres345.hemisphere.feature.browser.selection.meetsLocked
import io.github.ctorres345.hemisphere.feature.browser.share.reduceShare
import io.github.ctorres345.hemisphere.feature.browser.share.withoutStaleSharing
import io.github.ctorres345.hemisphere.feature.browser.tabs.TabResult

/** The only place [BrowserUiState] changes. Pure: no I/O, no coroutines, no clock. */
fun reduce(
    state: BrowserUiState,
    result: BrowserResult,
): BrowserUiState =
    reduceResult(state, result)
        .withoutStaleNaming()
        .withoutStaleDelete()
        .withoutStaleDetails()
        .withoutStaleOpening()
        .withoutStaleSharing()
        .withPasswordAsked(result)

@Suppress("CyclomaticComplexMethod") // One branch per result, each a single call.
private fun reduceResult(
    state: BrowserUiState,
    result: BrowserResult,
): BrowserUiState =
    when (result) {
        is BrowserResult.Pane -> {
            state.withPane(result)
        }

        is BrowserResult.VolumesChanged -> {
            state.copy(volumes = result.volumes)
        }

        is BrowserResult.Naming -> {
            reduceNaming(state, result.result)
        }

        is BrowserResult.Clipboard -> {
            reduceClipboard(state, result.result)
        }

        is BrowserResult.Delete -> {
            reduceDelete(state, result.result)
        }

        is BrowserResult.ShowDetails -> {
            reduceDetails(state, result.result)
        }

        is BrowserResult.Bookmark -> {
            reduceBookmarks(state, result.result)
        }

        is BrowserResult.Extract -> {
            reduceExtract(state, result.result)
        }

        is BrowserResult.Password -> {
            state.copy(passwords = reducePassword(state.passwords, result.result))
        }

        is BrowserResult.OpenFile -> {
            reduceOpenFile(state, result.result)
        }

        is BrowserResult.Share -> {
            reduceShare(state, result.result)
        }

        is BrowserResult.EditText -> {
            state.copy(editing = result.file)
        }

        is BrowserResult.Receive -> {
            reduceReceive(state, result.result)
        }

        BrowserResult.PathCopied -> {
            state.withMessage(BrowserMessage.Kind.PathCopied)
        }

        // Only the message shown: a newer one that replaced it stays.
        is BrowserResult.MessageCleared -> {
            if (state.message?.id == result.id) state.copy(message = null) else state
        }

        is BrowserResult.PlacesChanged -> {
            state.withPlaces(result)
        }

        is BrowserResult.LayoutChanged -> {
            state.copy(shell = state.shell.copy(layout = result.layout))
        }

        is BrowserResult.Activated -> {
            state.withActive(result.pane)
        }
    }

/** Single shows only the active pane: there is no other pane to tap. */
private fun BrowserUiState.withActive(pane: PaneId): BrowserUiState =
    if (shell.layout == PaneLayout.Dual) copy(shell = shell.copy(activePane = pane)) else this

private fun BrowserUiState.withPane(result: BrowserResult.Pane): BrowserUiState {
    val pane = panes[result.pane] ?: return this
    val next = copy(panes = panes + (result.pane to reducePane(pane, result.result)))
    val change = result.result
    return when {
        change is PaneResult.Selection && pane.tab.meetsLocked(change.result) -> {
            next.withMessage(BrowserMessage.Kind.FolderIsPrivate)
        }

        change is PaneResult.ArchiveGone -> {
            next.withMessage(BrowserMessage.Kind.ArchiveGone)
        }

        change is PaneResult.Search && losesResults(result.pane, change.result) -> {
            next.withMessage(BrowserMessage.Kind.ResultsRemoved)
        }

        change is PaneResult.Tab && change.result is TabResult.Opened && pane.isFull -> {
            next.withMessage(BrowserMessage.Kind.TooManyTabs)
        }

        else -> {
            next
        }
    }
}

private fun BrowserUiState.losesResults(
    pane: PaneId,
    result: SearchResult,
): Boolean = result is SearchResult.Found && showsResultsOn(pane) { it in result.results.gone }

/**
 * The new places, with every folder on a volume that can no longer be read out of the panes' history. A folder granted
 * by hand stays listed after its card is pulled, asking for a grant, so being listed is not enough. A pane that showed
 * one moves home, and only a tab on screen says so: a hidden tab or pane moves quietly. A search that loses results
 * says so too. When home itself cannot be read there is nowhere to go, so the panes stay and show their error. They
 * stay too while the list is not settled: a restored pane's card may only be slow to answer.
 */
private fun BrowserUiState.withPlaces(result: BrowserResult.PlacesChanged): BrowserUiState {
    val readable = result.places.filter { it.volume.access.browsable }.mapTo(HashSet()) { it.volume.id }
    val listed = copy(places = result.places, placesSettled = result.settled)
    if (!result.settled || result.home.volume !in readable) return listed
    val kept = PaneResult.VolumesChanged(readable, result.home)
    val next =
        listed
            .copy(panes = panes.mapValues { (_, pane) -> reducePane(pane, kept) })
            .withoutDialogsOff(readable)
    val moved =
        shownPanes.any {
            panes
                .getValue(it)
                .tab.folder.storage !in readable
        }
    val resultsWent = shownPanes.any { pane -> showsResultsOn(pane) { it !in readable } }
    return when {
        moved -> next.withMessage(BrowserMessage.Kind.VolumeRemoved)
        resultsWent -> next.withMessage(BrowserMessage.Kind.ResultsRemoved)
        else -> next
    }
}

/** A search result can be on another volume than the folder that is open: its dialog goes with its card. */
private fun BrowserUiState.withoutDialogsOff(readable: Set<VolumeId>): BrowserUiState =
    copy(
        naming = naming?.takeIf { it.folder.storage in readable },
        details = details?.takeIf { shown -> shown.items.all { it.folder.storage in readable } },
        deleting = deleting?.takeIf { dialog -> dialog.what.items.all { it.folder.storage in readable } },
    )

/** Shows a message of [kind], in place of the one showing. */
internal fun BrowserUiState.withMessage(kind: BrowserMessage.Kind): BrowserUiState {
    val id = lastMessageId + 1
    return copy(message = BrowserMessage(id, kind), lastMessageId = id)
}
