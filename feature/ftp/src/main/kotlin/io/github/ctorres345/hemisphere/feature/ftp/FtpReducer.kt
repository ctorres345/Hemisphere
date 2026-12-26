package io.github.ctorres345.hemisphere.feature.ftp

import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FtpServerState

/** The only place [FtpUiState] changes. Pure: no I/O, no coroutines, no clock. */
@Suppress("CyclomaticComplexMethod") // One branch per result.
fun reduce(
    state: FtpUiState,
    result: FtpResult,
): FtpUiState =
    when (result) {
        is FtpResult.SharingChanged -> {
            // The password shows only beside the address: a server that is off has none.
            val on = result.sharing.server is FtpServerState.On
            state.copy(sharing = result.sharing, password = state.password.takeIf { on })
        }

        is FtpResult.SettingsLoaded -> {
            state.copy(settings = result.settings)
        }

        is FtpResult.PasswordShown -> {
            val on = state.sharing?.server is FtpServerState.On
            state.copy(password = if (result.shown && on) ShownPassword() else null)
        }

        is FtpResult.PasswordRead -> {
            // Hidden again before it was read.
            if (state.password == null) state else state.copy(password = ShownPassword(result.text))
        }

        is FtpResult.Copying -> {
            state.copy(copying = result.copy)
        }

        is FtpResult.PickerOpened -> {
            val left = state.picker?.folder?.takeIf { it.segments.isNotEmpty() && it.parent() == result.folder }
            val places = state.picker?.places.orEmpty()
            state.copy(picker = FolderPicker(places, result.folder, cameFrom = left?.name))
        }

        FtpResult.PickerClosed -> {
            state.copy(picker = null)
        }

        is FtpResult.PlacesRead -> {
            state.copy(picker = state.picker?.copy(places = result.places))
        }

        is FtpResult.FolderRead -> {
            val picker = state.picker?.takeIf { it.folder == result.folder }
            val folders = result.listing.entries.filter { it.kind == Entry.Kind.Folder }
            if (picker ==
                null
            ) {
                state
            } else {
                state.copy(picker = picker.copy(listing = result.listing.copy(entries = folders)))
            }
        }

        is FtpResult.Told -> {
            val number = state.messages + 1
            state.copy(message = FtpMessage(number, result.kind), messages = number)
        }

        is FtpResult.MessageCleared -> {
            if (state.message?.number == result.number) state.copy(message = null) else state
        }
    }
