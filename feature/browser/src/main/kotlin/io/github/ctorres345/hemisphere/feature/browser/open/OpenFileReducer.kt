package io.github.ctorres345.hemisphere.feature.browser.open

import io.github.ctorres345.hemisphere.feature.browser.BrowserMessage
import io.github.ctorres345.hemisphere.feature.browser.BrowserUiState
import io.github.ctorres345.hemisphere.feature.browser.withMessage

/** Pure: no I/O, no coroutines, no clock. A new file replaces one still waiting, whose end is then ignored. */
internal fun reduceOpenFile(
    state: BrowserUiState,
    result: OpenFileResult,
): BrowserUiState =
    when (result) {
        is OpenFileResult.Asked -> {
            val id = state.lastOpeningId + 1
            state.copy(opening = FileOpening(id, result.file, result.hasActiveJobs), lastOpeningId = id)
        }

        is OpenFileResult.Ended -> {
            if (state.opening?.id != result.id) return state
            val done = state.copy(opening = null)
            if (result.problem == null) done else done.withMessage(BrowserMessage.Kind.NotOpened(result.problem))
        }
    }

/** This state without a file whose pane left its folder before it opened: a slow card must not open it later. */
internal fun BrowserUiState.withoutStaleOpening(): BrowserUiState {
    val file = opening?.file ?: return this
    return if (isIn(file.pane, file.folder)) this else copy(opening = null)
}
