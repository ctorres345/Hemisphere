package io.github.ctorres345.hemisphere.feature.browser.access

import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.ctorres345.hemisphere.core.domain.files.ObserveFolderReadyUseCase
import io.github.ctorres345.hemisphere.core.domain.files.ObserveStorageAccessUseCase
import io.github.ctorres345.hemisphere.core.domain.files.PickFolderUseCase
import io.github.ctorres345.hemisphere.core.domain.files.RecordStoragePermissionResultUseCase
import io.github.ctorres345.hemisphere.core.mvi.MviViewModel
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Follows storage access and turns the Grant button into the system page to open. "Pick a folder
 * instead" asks for the system tree picker; once a picked folder can be browsed, [AccessUiState.folderReady]
 * lets the app past this screen.
 */
@HiltViewModel
class AccessViewModel
    @Inject
    constructor(
        observeStorageAccess: ObserveStorageAccessUseCase,
        observeFolderReady: ObserveFolderReadyUseCase,
        private val recordPermissionResult: RecordStoragePermissionResultUseCase,
        private val pickFolder: PickFolderUseCase,
    ) : MviViewModel<AccessUiState, AccessIntent, AccessResult>(AccessUiState(), ::reduce) {
        init {
            viewModelScope.launch {
                observeStorageAccess().collect { emit(AccessResult.AccessChanged(it)) }
            }
            viewModelScope.launch {
                observeFolderReady().collect { emit(AccessResult.FolderReadyChanged(it)) }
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
            }
        }
    }
