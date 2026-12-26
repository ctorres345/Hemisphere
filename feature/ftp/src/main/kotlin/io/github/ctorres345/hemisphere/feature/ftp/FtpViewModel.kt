package io.github.ctorres345.hemisphere.feature.ftp

import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.ctorres345.hemisphere.core.domain.files.ObserveFolderUseCase
import io.github.ctorres345.hemisphere.core.domain.files.ObservePlacesUseCase
import io.github.ctorres345.hemisphere.core.domain.ftp.GetFtpPasswordUseCase
import io.github.ctorres345.hemisphere.core.domain.ftp.ObserveFtpSharingUseCase
import io.github.ctorres345.hemisphere.core.domain.ftp.RenewFtpPasswordUseCase
import io.github.ctorres345.hemisphere.core.domain.ftp.SetFtpChangesAllowedUseCase
import io.github.ctorres345.hemisphere.core.domain.ftp.SetFtpFolderUseCase
import io.github.ctorres345.hemisphere.core.domain.ftp.SetFtpPortUseCase
import io.github.ctorres345.hemisphere.core.domain.ftp.StartFtpServerUseCase
import io.github.ctorres345.hemisphere.core.domain.ftp.StopFtpServerUseCase
import io.github.ctorres345.hemisphere.core.domain.settings.ObserveSettingsUseCase
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.mvi.MviViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.IOException
import javax.inject.Inject

@HiltViewModel
class FtpViewModel
    @Inject
    @Suppress("LongParameterList") // One use case per action (architecture §6.2), and Hilt fills them in.
    constructor(
        observeSharing: ObserveFtpSharingUseCase,
        observeSettings: ObserveSettingsUseCase,
        private val startServer: StartFtpServerUseCase,
        private val stopServer: StopFtpServerUseCase,
        private val getPassword: GetFtpPasswordUseCase,
        private val renewPassword: RenewFtpPasswordUseCase,
        private val setChangesAllowed: SetFtpChangesAllowedUseCase,
        private val setPort: SetFtpPortUseCase,
        private val setFolder: SetFtpFolderUseCase,
        private val observePlaces: ObservePlacesUseCase,
        private val observeFolder: ObserveFolderUseCase,
    ) : MviViewModel<FtpUiState, FtpIntent, FtpResult>(FtpUiState(), ::reduce) {
        /** Reads what the picker shows: the places, or one folder. */
        private var reading: Job? = null

        init {
            viewModelScope.launch { observeSharing().collect { emit(FtpResult.SharingChanged(it)) } }
            viewModelScope.launch { observeSettings().collect { emit(FtpResult.SettingsLoaded(it)) } }
        }

        override fun onIntent(intent: FtpIntent) {
            when (intent) {
                FtpIntent.Start -> {
                    startServer()
                }

                FtpIntent.Stop -> {
                    stopServer()
                }

                is FtpIntent.ShowPassword -> {
                    showPassword(intent.show)
                }

                FtpIntent.CopyPassword -> {
                    readPassword { emit(FtpResult.Copying(PasswordCopy(it))) }
                }

                is FtpIntent.Copied -> {
                    onCopied(intent.told)
                }

                FtpIntent.NewPassword -> {
                    save(FtpMessage.Kind.NewPassword) { renewPassword() }
                }

                is FtpIntent.AllowChanges -> {
                    save {
                        setChangesAllowed(intent.allowed)
                        true
                    }
                }

                is FtpIntent.PortChosen -> {
                    save { setPort(intent.port) }
                }

                FtpIntent.PickFolder -> {
                    open(null)
                }

                is FtpIntent.Picker -> {
                    onPicker(intent.intent)
                }

                is FtpIntent.MessageShown -> {
                    emit(FtpResult.MessageCleared(intent.number))
                }
            }
        }

        private fun showPassword(show: Boolean) {
            emit(FtpResult.PasswordShown(show))
            if (show) readPassword { emit(FtpResult.PasswordRead(it)) }
        }

        private fun readPassword(use: (String) -> Unit) {
            viewModelScope.launch {
                try {
                    use(getPassword())
                } catch (_: IOException) {
                    emit(FtpResult.PasswordShown(false))
                    emit(FtpResult.Told(FtpMessage.Kind.NoPassword))
                }
            }
        }

        private fun onCopied(told: Boolean) {
            emit(FtpResult.Copying(null))
            if (!told) emit(FtpResult.Told(FtpMessage.Kind.Copied))
        }

        /** Runs [write], which is false when the server is on and must stop first, then tells [done]. */
        private fun save(
            done: FtpMessage.Kind? = null,
            write: suspend () -> Boolean,
        ) {
            viewModelScope.launch {
                val message =
                    try {
                        if (write()) done else FtpMessage.Kind.StopFirst
                    } catch (_: IOException) {
                        FtpMessage.Kind.NotSaved
                    }
                if (message != null) emit(FtpResult.Told(message))
            }
        }

        private fun onPicker(intent: PickerIntent) {
            val folder = state.value.picker?.folder
            when (intent) {
                is PickerIntent.Open -> {
                    open(intent.folder)
                }

                PickerIntent.Up -> {
                    if (folder == null) close() else open(folder.takeIf { it.segments.isNotEmpty() }?.parent())
                }

                PickerIntent.Choose -> {
                    if (folder != null) save { setFolder(folder) }
                    close()
                }

                PickerIntent.Close -> {
                    close()
                }
            }
        }

        private fun open(folder: FsPath?) {
            reading?.cancel()
            emit(FtpResult.PickerOpened(folder))
            reading =
                viewModelScope.launch {
                    if (folder == null) {
                        observePlaces().collect { emit(FtpResult.PlacesRead(it.places)) }
                    } else {
                        observeFolder(folder).collect { emit(FtpResult.FolderRead(folder, it)) }
                    }
                }
        }

        private fun close() {
            reading?.cancel()
            emit(FtpResult.PickerClosed)
        }
    }
