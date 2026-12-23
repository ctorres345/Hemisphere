package io.github.ctorres345.hemisphere.feature.browser.pane

import io.github.ctorres345.hemisphere.core.model.Listing
import io.github.ctorres345.hemisphere.feature.browser.selection.prunedTo
import io.github.ctorres345.hemisphere.feature.browser.selection.reduceSelection
import io.github.ctorres345.hemisphere.feature.browser.selection.withoutLocked

/**
 * The one reducer for a pane, shared by both panes (architecture §6.1). Pure: no I/O, no coroutines,
 * no clock. Every result applies to the active tab.
 */
fun reducePane(
    pane: PaneState,
    result: PaneResult,
): PaneState =
    pane.copy(
        tabs =
            pane.tabs.mapIndexed { i, tab ->
                if (i ==
                    pane.activeTab
                ) {
                    reduceTab(tab, result)
                } else {
                    tab
                }
            },
    )

private fun reduceTab(
    tab: TabState,
    result: PaneResult,
): TabState =
    when (result) {
        is PaneResult.Opened -> {
            val backStack = tab.backStack.pushed(result.folder)
            TabState(
                backStack = backStack,
                anchors = tab.anchors.with(tab.folder, result.leaving).keptFor(backStack),
            )
        }

        PaneResult.WentBack -> {
            if (!tab.canGoBack) {
                tab
            } else {
                val backStack = tab.backStack.popped()
                TabState(backStack = backStack, anchors = tab.anchors.keptFor(backStack))
            }
        }

        is PaneResult.VolumesChanged -> {
            tab.keptOn(result)
        }

        is PaneResult.ListingStarted -> {
            when {
                result.folder != tab.folder -> {
                    tab
                }

                // Android keeps it private: nothing to read, so the listing is done and empty, and no row
                // stays selected.
                result.lock.locked -> {
                    tab.copy(
                        lock = result.lock,
                        listing = Listing(emptyList(), complete = true),
                        selection = emptySet(),
                        selectionAnchor = null,
                    )
                }

                // A retry keeps the rows already shown, so the list does not flash empty.
                else -> {
                    tab
                        .copy(lock = result.lock, listing = tab.listing.copy(complete = false, error = null))
                        .withoutLocked()
                }
            }
        }

        is PaneResult.ListingChanged -> {
            // A late emission from a folder already left never wins (templates/screen.md).
            if (result.folder != tab.folder) {
                tab
            } else {
                tab.prunedTo(result.listing).copy(listing = result.listing).withoutLocked()
            }
        }

        is PaneResult.Selection -> {
            reduceSelection(tab, result.result)
        }
    }

/** The tab without the folders on volumes that are gone. The open folder stays as it is, or home opens. */
private fun TabState.keptOn(volumes: PaneResult.VolumesChanged): TabState {
    val left = backStack.keptOn(volumes.readable)
    if (left == backStack) return this
    val stays = folder.volume in volumes.readable
    val next = if (stays || left.lastOrNull() == volumes.home) left else left.pushed(volumes.home)
    val anchors = anchors.keptFor(next)
    return if (stays) copy(backStack = next, anchors = anchors) else TabState(backStack = next, anchors = anchors)
}
