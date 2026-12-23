package io.github.ctorres345.hemisphere.feature.browser

import io.github.ctorres345.hemisphere.feature.browser.layout.PaneLayout
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneResult
import io.github.ctorres345.hemisphere.feature.browser.pane.reducePane
import io.github.ctorres345.hemisphere.feature.browser.selection.meetsLocked

/** The only place [BrowserUiState] changes. Pure: no I/O, no coroutines, no clock. */
fun reduce(
    state: BrowserUiState,
    result: BrowserResult,
): BrowserUiState =
    when (result) {
        is BrowserResult.Pane -> {
            val pane = state.panes[result.pane] ?: return state
            val next = state.copy(panes = state.panes + (result.pane to reducePane(pane, result.result)))
            val refused = result.result is PaneResult.Selection && pane.tab.meetsLocked(result.result.result)
            if (refused) next.withMessage(BrowserMessage.Kind.FolderIsPrivate) else next
        }

        is BrowserResult.VolumesChanged -> {
            state.copy(volumes = result.volumes)
        }

        BrowserResult.PathCopied -> {
            state.withMessage(BrowserMessage.Kind.PathCopied)
        }

        // Only the message shown: a newer one that replaced it stays.
        is BrowserResult.MessageCleared -> {
            if (state.message?.id == result.id) state.copy(message = null) else state
        }

        is BrowserResult.LayoutChanged -> {
            state.copy(shell = state.shell.copy(layout = result.layout))
        }

        // Single shows only the active pane: there is no other pane to tap.
        is BrowserResult.Activated -> {
            if (state.shell.layout != PaneLayout.Dual) return state
            state.copy(shell = state.shell.copy(activePane = result.pane))
        }
    }

/** Shows a message of [kind], in place of the one showing. */
private fun BrowserUiState.withMessage(kind: BrowserMessage.Kind): BrowserUiState {
    val id = lastMessageId + 1
    return copy(message = BrowserMessage(id, kind), lastMessageId = id)
}
