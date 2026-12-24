package io.github.ctorres345.hemisphere.feature.settings.licenses

/** The only place [LicensesUiState] changes. Pure: no I/O, no coroutines, no clock. */
fun reduce(
    state: LicensesUiState,
    result: LicensesResult,
): LicensesUiState =
    when (result) {
        is LicensesResult.Loaded -> state.copy(licenses = result.licenses)
        is LicensesResult.SettingsLoaded -> state.copy(settings = result.settings)
        is LicensesResult.Opened -> state.copy(open = result.owner)
        LicensesResult.Closed -> state.copy(open = null)
    }
