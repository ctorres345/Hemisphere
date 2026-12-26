package io.github.ctorres345.hemisphere.feature.browser.details

import io.github.ctorres345.hemisphere.feature.browser.BrowserUiState

/** Pure: no I/O, no coroutines, no clock. What was learned for a sheet that closed meanwhile is dropped. */
internal fun reduceDetails(
    state: BrowserUiState,
    result: DetailsResult,
): BrowserUiState =
    when (result) {
        is DetailsResult.Opened -> state.copy(details = result.details)
        is DetailsResult.Counted -> state.copy(details = state.details?.copy(total = result.total))
        is DetailsResult.FactsRead -> state.copy(details = state.details?.copy(facts = result.facts))
        is DetailsResult.ChecksumsRead -> state.copy(details = state.details?.copy(checksums = result.progress))
        is DetailsResult.ComparedWith -> state.copy(details = state.details?.copy(expected = result.expected))
        DetailsResult.Closed -> state.copy(details = null)
    }

/** This state without a details sheet whose pane left its folder, such as one on a card that was pulled. */
internal fun BrowserUiState.withoutStaleDetails(): BrowserUiState {
    val shown = details ?: return this
    return if (isIn(shown.pane, shown.folder)) this else copy(details = null)
}
