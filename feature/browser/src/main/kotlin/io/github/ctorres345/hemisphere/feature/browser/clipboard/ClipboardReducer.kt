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
                .withoutSelected(result.pane, result.clipboard.from, result.clipboard.entries)
                .withNotice(ClipboardNotice.Filled(result.clipboard.entries.size))
        }

        is ClipboardResult.Queued -> {
            val name = state.nameOf(result.into)
            val notice = ClipboardNotice.Queued(result.clipboard.action, result.count, name, result.skipped)
            val sent =
                if (result.pane == null) {
                    state.withoutOnTray(result.clipboard)
                } else {
                    state.withoutSelected(result.pane, result.clipboard.from, result.clipboard.entries)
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
