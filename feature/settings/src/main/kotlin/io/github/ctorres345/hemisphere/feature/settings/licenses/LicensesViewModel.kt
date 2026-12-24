package io.github.ctorres345.hemisphere.feature.settings.licenses

import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.ctorres345.hemisphere.core.domain.licenses.GetLicensesUseCase
import io.github.ctorres345.hemisphere.core.domain.settings.ObserveSettingsUseCase
import io.github.ctorres345.hemisphere.core.mvi.MviViewModel
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Reads the licenses once, follows the saved settings for the layout pin, and keeps which text is open. */
@HiltViewModel
class LicensesViewModel
    @Inject
    constructor(
        getLicenses: GetLicensesUseCase,
        observeSettings: ObserveSettingsUseCase,
    ) : MviViewModel<LicensesUiState, LicensesIntent, LicensesResult>(LicensesUiState(), ::reduce) {
        init {
            viewModelScope.launch { emit(LicensesResult.Loaded(getLicenses())) }
            viewModelScope.launch { observeSettings().collect { emit(LicensesResult.SettingsLoaded(it)) } }
        }

        override fun onIntent(intent: LicensesIntent) {
            when (intent) {
                is LicensesIntent.Open -> emit(LicensesResult.Opened(intent.owner))
                LicensesIntent.Close -> emit(LicensesResult.Closed)
            }
        }
    }
