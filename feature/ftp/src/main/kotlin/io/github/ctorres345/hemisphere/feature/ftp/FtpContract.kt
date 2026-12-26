package io.github.ctorres345.hemisphere.feature.ftp

import io.github.ctorres345.hemisphere.core.domain.files.Place
import io.github.ctorres345.hemisphere.core.domain.ftp.FtpSharing
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FtpServerState
import io.github.ctorres345.hemisphere.core.model.Listing
import io.github.ctorres345.hemisphere.core.model.Settings

/**
 * Everything "Share over Wi-Fi" shows. [sharing] and the saved [settings], which hold the layout pin, are null until
 * they are read. [password] is null while it is hidden. [picker] is there while the user chooses the folder.
 */
data class FtpUiState(
    val sharing: FtpSharing? = null,
    val settings: Settings? = null,
    val password: ShownPassword? = null,
    val copying: PasswordCopy? = null,
    val picker: FolderPicker? = null,
    val message: FtpMessage? = null,
    val messages: Int = 0,
) {
    /** Start would work, as far as the screen knows. */
    val canStart: Boolean get() = sharing?.hasNetwork == true && sharing.folder != null
}

val FtpSharing.isOff: Boolean get() = server is FtpServerState.Off

/**
 * The user asked to see the password. [text] is null until it is read: the screen already keeps itself out of
 * screenshots by then.
 */
data class ShownPassword(
    val text: String? = null,
) {
    /** So the password gets in no log with the state. */
    override fun toString() = "ShownPassword"
}

/** The password on its way to the clipboard, until [FtpIntent.Copied]. */
data class PasswordCopy(
    val text: String,
) {
    override fun toString() = "PasswordCopy"
}

/**
 * The folder the user looks at while choosing the one to share: the list of [places] while [folder] is null, else the
 * folders in it. [listing] holds only those, and is null until the first of them are read. [cameFrom] is the folder
 * the user just left for the one above it.
 */
data class FolderPicker(
    val places: List<Place> = emptyList(),
    val folder: FsPath? = null,
    val listing: Listing? = null,
    val cameFrom: String? = null,
) {
    /** A folder that cannot be read cannot be shared. */
    val canChoose: Boolean get() = folder != null && listing?.error == null

    val folders: List<Entry> get() = listing?.entries.orEmpty()
}

/** A message for the snackbar. [number] tells it from the one before. */
data class FtpMessage(
    val number: Int,
    val kind: Kind,
) {
    enum class Kind {
        NotSaved,
        NoPassword,
        NewPassword,
        Copied,

        /** The server went on meanwhile, so the change was not made. */
        StopFirst,
    }
}

/** Everything the screen sends to its ViewModel. */
sealed interface FtpIntent {
    /** Also when the user refused what Android asks before it: [FtpUiState.sharing] then says why it did not start. */
    data object Start : FtpIntent

    data object Stop : FtpIntent

    data class ShowPassword(
        val show: Boolean,
    ) : FtpIntent

    data object CopyPassword : FtpIntent

    /** The address, the user name or the password is on the clipboard. [told]: Android showed that already. */
    data class Copied(
        val told: Boolean,
    ) : FtpIntent

    data object NewPassword : FtpIntent

    data class AllowChanges(
        val allowed: Boolean,
    ) : FtpIntent

    data class PortChosen(
        val port: Int,
    ) : FtpIntent

    data object PickFolder : FtpIntent

    data class Picker(
        val intent: PickerIntent,
    ) : FtpIntent

    data class MessageShown(
        val number: Int,
    ) : FtpIntent
}

sealed interface PickerIntent {
    data class Open(
        val folder: FsPath,
    ) : PickerIntent

    /** To the folder above, from the root of a storage to the list of places, and from there out. */
    data object Up : PickerIntent

    /** Shares the open folder. */
    data object Choose : PickerIntent

    data object Close : PickerIntent
}

/** Everything that can change [FtpUiState]. */
sealed interface FtpResult {
    data class SharingChanged(
        val sharing: FtpSharing,
    ) : FtpResult

    data class SettingsLoaded(
        val settings: Settings,
    ) : FtpResult

    data class PasswordShown(
        val shown: Boolean,
    ) : FtpResult

    data class PasswordRead(
        val text: String,
    ) : FtpResult {
        override fun toString() = "PasswordRead"
    }

    /** null when it is on the clipboard. */
    data class Copying(
        val copy: PasswordCopy?,
    ) : FtpResult

    data class PickerOpened(
        val folder: FsPath?,
    ) : FtpResult

    data object PickerClosed : FtpResult

    data class PlacesRead(
        val places: List<Place>,
    ) : FtpResult

    data class FolderRead(
        val folder: FsPath,
        val listing: Listing,
    ) : FtpResult

    data class Told(
        val kind: FtpMessage.Kind,
    ) : FtpResult

    data class MessageCleared(
        val number: Int,
    ) : FtpResult
}
