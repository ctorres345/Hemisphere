package io.github.ctorres345.hemisphere.feature.browser.access

import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.ctorres345.hemisphere.core.domain.files.BrowseWithoutAccessUseCase
import io.github.ctorres345.hemisphere.core.domain.files.LimitedBrowsing
import io.github.ctorres345.hemisphere.core.domain.files.ObserveLimitedBrowsingUseCase
import io.github.ctorres345.hemisphere.core.domain.files.ObserveStorageAccessUseCase
import io.github.ctorres345.hemisphere.core.domain.files.PickFolderUseCase
import io.github.ctorres345.hemisphere.core.domain.files.RecordStoragePermissionResultUseCase
import io.github.ctorres345.hemisphere.core.mvi.MviViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.IOException
import javax.inject.Inject

/**
 * Follows storage access and turns the Grant button into the system page to open. "Pick a folder
 * instead" asks for the system tree picker. Once access is granted, a picked folder can be browsed, or the user
 * goes on without access, [AccessUiState.canBrowse] lets the app past this screen.
 */
@HiltViewModel
class AccessViewModel
    @Inject
    constructor(
        observeStorageAccess: ObserveStorageAccessUseCase,
        observeLimitedBrowsing: ObserveLimitedBrowsingUseCase,
        private val recordPermissionResult: RecordStoragePermissionResultUseCase,
        private val pickFolder: PickFolderUseCase,
        private val browseWithoutAccess: BrowseWithoutAccessUseCase,
    ) : MviViewModel<AccessUiState, AccessIntent, AccessResult>(AccessUiState(), ::reduce) {
        init {
            viewModelScope.launch {
                observeStorageAccess().collect { emit(AccessResult.AccessChanged(it)) }
            }
            viewModelScope.launch {
                observeLimitedBrowsing().collect { emit(AccessResult.LimitedChanged(it)) }
            }
            viewModelScope.launch {
                // A card that hangs while it is read must not keep the app on an empty screen.
                delay(READ_TIMEOUT_MS)
                if (state.value.limited == null) emit(AccessResult.LimitedChanged(LimitedBrowsing.Unavailable))
            }
        }

        override fun onIntent(intent: AccessIntent) {
            when (intent) {
                AccessIntent.GrantClicked -> {
                    emit(AccessResult.GrantRequested)
                }

                AccessIntent.LaunchHandled -> {
                    emit(AccessResult.LaunchCleared)
                }

                is AccessIntent.PermissionResult -> {
                    recordPermissionResult(intent.granted, intent.canAskAgain)
                }

                AccessIntent.PickFolderClicked -> {
                    pickFolder()
                }

                AccessIntent.ContinueClicked -> {
                    goOn()
                }
            }
        }

        private fun goOn() {
            viewModelScope.launch {
                // A failed write keeps the screen; the user can tap again.
                try {
                    browseWithoutAccess()
                } catch (ignored: IOException) {
                }
            }
        }

        private companion object {
            const val READ_TIMEOUT_MS = 2_000L
        }
    }
