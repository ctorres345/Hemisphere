package io.github.ctorres345.hemisphere.feature.crash

import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.ctorres345.hemisphere.core.domain.crash.DeleteCrashReportUseCase
import io.github.ctorres345.hemisphere.core.domain.crash.GetCrashReportUseCase
import io.github.ctorres345.hemisphere.core.mvi.MviViewModel
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/** Offers the report of the last crash. It is kept until the user closes it, so none is lost to a restart. */
@HiltViewModel
class CrashViewModel
    @Inject
    constructor(
        getCrashReport: GetCrashReportUseCase,
        private val deleteCrashReport: DeleteCrashReportUseCase,
    ) : MviViewModel<CrashUiState, CrashIntent, CrashResult>(CrashUiState(), ::reduce) {
        init {
            viewModelScope.launch { emit(CrashResult.Loaded(getCrashReport())) }
        }

        override fun onIntent(intent: CrashIntent) {
            when (intent) {
                CrashIntent.Close -> {
                    emit(CrashResult.Closed)
                    // Leaving the app right away must not keep the report.
                    viewModelScope.launch { withContext(NonCancellable) { deleteCrashReport() } }
                }
            }
        }
    }
