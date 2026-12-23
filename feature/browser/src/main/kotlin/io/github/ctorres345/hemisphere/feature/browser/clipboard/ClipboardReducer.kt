package io.github.ctorres345.hemisphere.feature.browser.clipboard

import io.github.ctorres345.hemisphere.feature.browser.BrowserMessage
import io.github.ctorres345.hemisphere.feature.browser.BrowserUiState
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneId
import io.github.ctorres345.hemisphere.feature.browser.selection.withoutSelected
import io.github.ctorres345.hemisphere.feature.browser.withMessage

/** Pure: no I/O, no coroutines, no clock. */
internal fun reduceClipboard(
    state: BrowserUiState,
    result: ClipboardResult,
): BrowserUiState =
    when (result) {
        is ClipboardResult.Filled -> {
            state
                .copy(shell = state.shell.copy(clipboard = result.clipboard))
                .withoutSelected(result.pane, result.clipboard)
                .withNotice(ClipboardNotice.Filled(result.clipboard.entries.size))
        }

        is ClipboardResult.Queued -> {
            val name = state.nameOf(result.into)
            val notice = ClipboardNotice.Queued(result.clipboard.action, result.count, name, result.skipped)
            val sent =
                if (result.pane == null) {
                    state.withoutOnTray(result.clipboard)
                } else {
                    state.withoutSelected(result.pane, result.clipboard)
                }
            sent.withNotice(notice)
        }

        is ClipboardResult.Refused -> {
            val left = if (result.reason == ClipboardRefusal.Gone) state.withoutOnTray(result.clipboard) else state
            left.withNotice(ClipboardNotice.Refused(result.clipboard.action, result.reason))
        }

        ClipboardResult.Cleared -> {
            state.copy(shell = state.shell.copy(clipboard = null))
        }
    }

private fun BrowserUiState.withoutOnTray(done: Clipboard): BrowserUiState =
    if (shell.clipboard == done) copy(shell = shell.copy(clipboard = null)) else this

private fun BrowserUiState.withNotice(notice: ClipboardNotice): BrowserUiState =
    withMessage(BrowserMessage.Kind.Clipboard(notice))

private fun BrowserUiState.withoutSelected(
    pane: PaneId,
    clipboard: Clipboard,
): BrowserUiState {
    val shown = panes[pane]?.takeIf { it.tab.folder == clipboard.from } ?: return this
    return copy(panes = panes + (pane to shown.withTab(shown.tab.withoutSelected(clipboard.entries))))
}
