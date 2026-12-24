package io.github.ctorres345.hemisphere.feature.settings

/** The only place [SettingsUiState] changes. Pure: no I/O, no coroutines, no clock. */
fun reduce(
    state: SettingsUiState,
    result: SettingsResult,
): SettingsUiState =
    when (result) {
        is SettingsResult.SettingsLoaded -> {
            state.copy(settings = result.settings)
        }

        SettingsResult.SaveFailed -> {
            val number = state.failedSaves + 1
            state.copy(saveFailed = number, failedSaves = number)
        }

        is SettingsResult.SaveErrorCleared -> {
            if (state.saveFailed == result.number) state.copy(saveFailed = null) else state
        }
    }
