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
        is DeleteResult.Asked -> {
            state.openUnlessAnotherDialog(result.dialog)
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
            state.withNotice(DeleteNotice.Refused(result.reason, result.undo))
        }

        DeleteResult.UndoQueued -> {
            state.withNotice(DeleteNotice.UndoQueued)
        }

        DeleteResult.TrashOpened -> {
            val notice = (state.message?.kind as? BrowserMessage.Kind.Delete)?.notice
            if (notice?.undoes != null) state.copy(message = null) else state
        }
    }

/** This state without a danger dialog whose pane left its folder, such as one on a card that was pulled. */
internal fun BrowserUiState.withoutStaleDelete(): BrowserUiState {
    val what = deleting?.what ?: return this
    return if (isIn(what.pane, what.folder)) this else copy(deleting = null)
}

private fun BrowserUiState.openUnlessAnotherDialog(dialog: DeleteDialog): BrowserUiState =
    if (naming == null && deleting == null) copy(deleting = dialog) else this

private fun BrowserUiState.withNotice(notice: DeleteNotice): BrowserUiState =
    withMessage(BrowserMessage.Kind.Delete(notice))
