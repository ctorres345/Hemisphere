package io.github.ctorres345.hemisphere.feature.browser.delete

import io.github.ctorres345.hemisphere.feature.browser.BrowserMessage
import io.github.ctorres345.hemisphere.feature.browser.BrowserUiState
import io.github.ctorres345.hemisphere.feature.browser.selection.withoutSelected
import io.github.ctorres345.hemisphere.feature.browser.withMessage

/** Pure: no I/O, no coroutines, no clock. */
internal fun reduceDelete(
    state: BrowserUiState,
    result: DeleteResult,
): BrowserUiState =
    when (result) {
        // Looking for Trash takes a moment, in which the user can open the name dialog: never two dialogs.
        is DeleteResult.Asked -> {
            if (state.naming == null) state.copy(deleting = result.dialog) else state
        }

        DeleteResult.Closed -> {
            state.copy(deleting = null)
        }

        is DeleteResult.Trashed -> {
            state
                .withoutSelected(
                    result.what.pane,
                    result.what.folder,
                    result.what.entries,
                ).withNotice(DeleteNotice.Trashed(result.what.entries.size, result.job))
        }

        is DeleteResult.DeletedForever -> {
            state
                .withoutSelected(
                    result.what.pane,
                    result.what.folder,
                    result.what.entries,
                ).withNotice(DeleteNotice.DeletedForever(result.what.entries.size))
        }

        is DeleteResult.Refused -> {
            state.withNotice(DeleteNotice.Refused(result.reason))
        }

        DeleteResult.UndoQueued -> {
            state.withNotice(DeleteNotice.UndoQueued)
        }
    }

/** This state without a danger dialog whose pane left its folder, such as one on a card that was pulled. */
internal fun BrowserUiState.withoutStaleDelete(): BrowserUiState {
    val what = deleting?.what ?: return this
    return if (panes[what.pane]?.tab?.folder == what.folder) this else copy(deleting = null)
}

private fun BrowserUiState.withNotice(notice: DeleteNotice): BrowserUiState =
    withMessage(BrowserMessage.Kind.Delete(notice))
