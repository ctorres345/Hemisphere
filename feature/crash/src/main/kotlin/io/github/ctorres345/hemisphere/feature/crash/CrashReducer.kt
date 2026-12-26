package io.github.ctorres345.hemisphere.feature.crash

/** The only place [CrashUiState] changes. Pure: no I/O, no coroutines, no clock. */
fun reduce(
    state: CrashUiState,
    result: CrashResult,
): CrashUiState =
    when (result) {
        is CrashResult.Loaded -> state.copy(report = result.report)
        CrashResult.Closed -> state.copy(report = null)
    }
