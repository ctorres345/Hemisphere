package io.github.ctorres345.hemisphere.feature.browser

import io.github.ctorres345.hemisphere.core.domain.files.Place
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.PaneLayout
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.core.model.archive
import io.github.ctorres345.hemisphere.core.model.storage
import io.github.ctorres345.hemisphere.feature.browser.bookmarks.BookmarkIntent
import io.github.ctorres345.hemisphere.feature.browser.bookmarks.BookmarkNotice
import io.github.ctorres345.hemisphere.feature.browser.bookmarks.BookmarkResult
import io.github.ctorres345.hemisphere.feature.browser.bookmarks.BookmarksState
import io.github.ctorres345.hemisphere.feature.browser.clipboard.Clipboard
import io.github.ctorres345.hemisphere.feature.browser.clipboard.ClipboardIntent
import io.github.ctorres345.hemisphere.feature.browser.clipboard.ClipboardNotice
import io.github.ctorres345.hemisphere.feature.browser.clipboard.ClipboardResult
import io.github.ctorres345.hemisphere.feature.browser.delete.DeleteDialog
import io.github.ctorres345.hemisphere.feature.browser.delete.DeleteIntent
import io.github.ctorres345.hemisphere.feature.browser.delete.DeleteNotice
import io.github.ctorres345.hemisphere.feature.browser.delete.DeleteResult
import io.github.ctorres345.hemisphere.feature.browser.details.Details
import io.github.ctorres345.hemisphere.feature.browser.details.DetailsIntent
import io.github.ctorres345.hemisphere.feature.browser.details.DetailsResult
import io.github.ctorres345.hemisphere.feature.browser.extract.ExtractNotice
import io.github.ctorres345.hemisphere.feature.browser.extract.ExtractResult
import io.github.ctorres345.hemisphere.feature.browser.layout.BrowserWindow
import io.github.ctorres345.hemisphere.feature.browser.open.FileOpening
import io.github.ctorres345.hemisphere.feature.browser.open.OpenFileResult
import io.github.ctorres345.hemisphere.feature.browser.open.OpenProblem
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneId
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneIntent
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneResult
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneState
import io.github.ctorres345.hemisphere.feature.browser.pane.ScrollAnchor
import io.github.ctorres345.hemisphere.feature.browser.password.PasswordIntent
import io.github.ctorres345.hemisphere.feature.browser.password.PasswordResult
import io.github.ctorres345.hemisphere.feature.browser.password.PasswordState
import io.github.ctorres345.hemisphere.feature.browser.receive.ReceiveIntent
import io.github.ctorres345.hemisphere.feature.browser.receive.ReceiveNotice
import io.github.ctorres345.hemisphere.feature.browser.receive.ReceiveResult
import io.github.ctorres345.hemisphere.feature.browser.receive.Received
import io.github.ctorres345.hemisphere.feature.browser.rename.NameDialog
import io.github.ctorres345.hemisphere.feature.browser.rename.NameIntent
import io.github.ctorres345.hemisphere.feature.browser.rename.NameResult
import io.github.ctorres345.hemisphere.feature.browser.share.ShareProblem
import io.github.ctorres345.hemisphere.feature.browser.share.ShareResult
import io.github.ctorres345.hemisphere.feature.browser.share.Sharing

/**
 * Everything the Browser screen shows (architecture §6.1): the shell and both panes. Single shows the
 * active pane only; Dual shows both, side by side. [places] is empty until the volumes are first read, and may lack a
 * card that is slow to answer until [placesSettled].
 *
 * [volumes] are the mounted volumes: the breadcrumbs name a folder's volume from them.
 *
 * [naming] is the open rename, new folder or new file dialog, if any.
 *
 * [bookmarks] are the folders Places lists under the volumes.
 *
 * [deleting] is the open question before a delete for good, if any.
 *
 * [passwords] holds the open question for the password of an archive, if any.
 *
 * [details] is what the details sheet shows, while it is open.
 *
 * [opening] is the tapped file the screen is to open in another app, cleared by [BrowserIntent.FileOpened].
 * [lastOpeningId] only grows, like [lastMessageId].
 *
 * [sharing] is the files the screen is to open the share sheet for, cleared by [BrowserIntent.FilesShared].
 * [lastSharingId] only grows too.
 *
 * [editing] is the file the screen is to open in the text editor, cleared by [BrowserIntent.EditorOpened].
 *
 * [received] is what another app sent, until it is saved or the user cancels.
 *
 * [message] is the one-off message to show in the snackbar, cleared by [BrowserIntent.MessageShown].
 * [lastMessageId] only grows, so a message never has the id of one already shown.
 */
data class BrowserUiState(
    val shell: ShellState = ShellState(),
    val panes: Map<PaneId, PaneState> = emptyMap(),
    val places: List<Place> = emptyList(),
    val placesSettled: Boolean = false,
    val volumes: List<Volume> = emptyList(),
    val bookmarks: BookmarksState = BookmarksState(),
    val naming: NameDialog? = null,
    val deleting: DeleteDialog? = null,
    val passwords: PasswordState = PasswordState(),
    val details: Details? = null,
    val opening: FileOpening? = null,
    val lastOpeningId: Int = 0,
    val sharing: Sharing? = null,
    val lastSharingId: Int = 0,
    val editing: FsPath? = null,
    val received: Received? = null,
    val message: BrowserMessage? = null,
    val lastMessageId: Int = 0,
) {
    /** Whether [pane] still has [folder] open: what waits for that pane goes when it leaves. */
    internal fun isIn(
        pane: PaneId,
        folder: FsPath,
    ): Boolean = panes[pane]?.tab?.folder == folder

    /** The pane that takes input and system back. */
    val activePane: PaneState? get() = panes[shell.activePane]

    /** The panes on screen, left to right: both in Dual, the active one in Single. */
    val shownPanes: List<PaneId>
        get() = if (shell.layout == PaneLayout.Dual) PaneId.entries else listOf(shell.activePane)

    /** [folder]'s name, or its volume's label at the root; null while the volume is not known. */
    fun nameOf(folder: FsPath): String? = volumes.nameOf(folder)
}

/** The volume that [folder], or the archive it is in, is on, unless it is not mounted or not known yet. */
internal fun List<Volume>.of(folder: FsPath): Volume? = firstOrNull { it.id == folder.storage }

/** The name of [folder], its archive's or volume's at a root; null when that is not known. */
internal fun List<Volume>.nameOf(folder: FsPath): String? =
    folder.name ?: folder.archive.let { if (it == null) of(folder)?.label else it.name }

/**
 * Screen-wide state: which pane is active and the layout shown. [clipboard] is what the tray holds in Single;
 * Dual keeps it but has no tray.
 */
data class ShellState(
    val activePane: PaneId = PaneId.Left,
    val layout: PaneLayout = PaneLayout.Single,
    val clipboard: Clipboard? = null,
)

/** A one-off message. A new [id] each time, so a repeated one shows again for its full time. */
data class BrowserMessage(
    val id: Int,
    val kind: Kind,
) {
    sealed interface Kind {
        /** A message with one text, whatever it is about. */
        sealed interface Plain : Kind

        /** The user tried to select a folder Android keeps private. */
        data object FolderIsPrivate : Plain

        /** The volume a pane on screen showed was removed, so the pane went to the home folder. */
        data object VolumeRemoved : Plain

        /** The archive a pane looked into was moved or changed, so the pane went to the home folder. */
        data object ArchiveGone : Plain

        /** A file is taken out of its archive for another app, which can take long. */
        data object Unpacking : Plain

        /** The volume that some search results on screen were on was removed, so they went. */
        data object ResultsRemoved : Plain

        /** The user copied a folder's path. */
        data object PathCopied : Plain

        /** The user asked for one more tab than a pane holds. */
        data object TooManyTabs : Plain

        /** The user gave a name that starts with a dot while hidden files do not show. */
        data object NameIsHidden : Plain

        /** A tapped file did not open. */
        data class NotOpened(
            val problem: OpenProblem,
        ) : Kind

        /** The share sheet did not open. */
        data class NotShared(
            val problem: ShareProblem,
        ) : Kind

        /** What Copy, Move or Paste did. */
        data class Clipboard(
            val notice: ClipboardNotice,
        ) : Kind

        /** What Delete or Undo did. */
        data class Delete(
            val notice: DeleteNotice,
        ) : Kind

        /** What a bookmark did. */
        data class Bookmark(
            val notice: BookmarkNotice,
        ) : Kind

        /** What Extract did. */
        data class Extract(
            val notice: ExtractNotice,
        ) : Kind

        /** The zip called [name] is being made. */
        data class Compressing(
            val name: String,
        ) : Kind

        /** What came of the files that another app sent. */
        data class Receive(
            val notice: ReceiveNotice,
        ) : Kind
    }
}

/** Everything the user can do on the Browser screen. */
sealed interface BrowserIntent {
    /** An intent for one pane. */
    data class Pane(
        val pane: PaneId,
        val intent: PaneIntent,
    ) : BrowserIntent

    /** The screen measured its window: on start, on rotation and on resize. */
    data class WindowChanged(
        val window: BrowserWindow,
    ) : BrowserIntent

    /** The user tapped [pane]; in Dual it becomes the active pane. */
    data class Activate(
        val pane: PaneId,
    ) : BrowserIntent

    /** The toolbar toggle: pin the other layout for this orientation. */
    data object ToggleLayout : BrowserIntent

    /** The screen is visible again; folders no longer watched are read again. */
    data object Started : BrowserIntent

    /** The screen is no longer visible; its folders stop being watched a few seconds later. */
    data object Stopped : BrowserIntent

    /** The screen came back to the foreground; a folder its provider cannot watch is read again. */
    data object Resumed : BrowserIntent

    /**
     * The user picked [folder] in Places, the root of a volume or a folder on one: open it in the active pane.
     * [leaving] is where the user was in the folder that pane leaves.
     */
    data class OpenPlace(
        val folder: FsPath,
        val leaving: ScrollAnchor?,
    ) : BrowserIntent

    /** What the user did with a bookmark in Places. */
    data class Bookmark(
        val intent: BookmarkIntent,
    ) : BrowserIntent

    /** The user picked "Grant access" for [volume], a card, USB drive or picked folder, in Places. */
    data class RequestGrant(
        val volume: Volume,
    ) : BrowserIntent

    /** Places came into view with its labels: read the free space again. */
    data object PlacesShown : BrowserIntent

    /** What the user did in the rename or new folder dialog. */
    data class Naming(
        val intent: NameIntent,
    ) : BrowserIntent

    /** What the user did on the clipboard tray. */
    data class Clipboard(
        val intent: ClipboardIntent,
    ) : BrowserIntent

    /** What the user did in the danger dialog, or on the message after a delete. */
    data class Delete(
        val intent: DeleteIntent,
    ) : BrowserIntent

    /** What the user did in the password dialog. */
    data class Password(
        val intent: PasswordIntent,
    ) : BrowserIntent

    /** What the user did in the details sheet. */
    data class ShowDetails(
        val intent: DetailsIntent,
    ) : BrowserIntent

    /** The screen started another app for the opening [id], or [problem] says why not. */
    data class FileOpened(
        val id: Int,
        val problem: OpenProblem?,
    ) : BrowserIntent

    /** The screen opened the share sheet for the sharing [id], or [problem] says why not. */
    data class FilesShared(
        val id: Int,
        val problem: ShareProblem?,
    ) : BrowserIntent

    /** The text editor opened for `editing`. */
    data object EditorOpened : BrowserIntent

    /** Files from another app: they arrived, or the user saved or dropped them. */
    data class Receive(
        val intent: ReceiveIntent,
    ) : BrowserIntent

    /** The screen put a folder's path on the system clipboard, and the system does not say so itself. */
    data object PathCopied : BrowserIntent

    /** The snackbar finished showing the message [id]. */
    data class MessageShown(
        val id: Int,
    ) : BrowserIntent
}

/** Everything that can change [BrowserUiState]. */
sealed interface BrowserResult {
    /** A result for one pane, reduced by `reducePane`. */
    data class Pane(
        val pane: PaneId,
        val result: PaneResult,
    ) : BrowserResult

    /** The layout shown changed. Both panes keep their state; Single shows the active one. */
    data class LayoutChanged(
        val layout: PaneLayout,
    ) : BrowserResult

    /**
     * The volumes changed. A pane on a volume no longer in [places] goes to the [home] folder, but not before
     * the list is [settled]: at start a card that is still being checked is missing from it.
     */
    data class PlacesChanged(
        val places: List<Place>,
        val home: FsPath,
        val settled: Boolean = true,
    ) : BrowserResult

    /** A volume was mounted, unmounted or granted. */
    data class VolumesChanged(
        val volumes: List<Volume>,
    ) : BrowserResult

    /** The rename or new folder dialog opened, changed or closed. */
    data class Naming(
        val result: NameResult,
    ) : BrowserResult

    /** Copy, Move or the clipboard tray did something. */
    data class Clipboard(
        val result: ClipboardResult,
    ) : BrowserResult

    /** Delete, its danger dialog or Undo did something. */
    data class Delete(
        val result: DeleteResult,
    ) : BrowserResult

    /** The details sheet opened, learned something or closed. */
    data class ShowDetails(
        val result: DetailsResult,
    ) : BrowserResult

    /** The bookmarks or the common folders changed, or the dialog that names a bookmark. */
    data class Bookmark(
        val result: BookmarkResult,
    ) : BrowserResult

    /** Extract did something. */
    data class Extract(
        val result: ExtractResult,
    ) : BrowserResult

    /** The password of an archive was asked for, tried or left. */
    data class Password(
        val result: PasswordResult,
    ) : BrowserResult

    /** A tapped file is to open in another app, or did. */
    data class OpenFile(
        val result: OpenFileResult,
    ) : BrowserResult

    /** [file] is to open in the text editor, or with null it did. */
    data class EditText(
        val file: FsPath?,
    ) : BrowserResult

    /** Files are to go to the share sheet, or did. */
    data class Share(
        val result: ShareResult,
    ) : BrowserResult

    /** Something happened with the files that another app sent. */
    data class Receive(
        val result: ReceiveResult,
    ) : BrowserResult

    /** A folder's path was copied: the user is told. */
    data object PathCopied : BrowserResult

    /** The message [id] was shown. */
    data class MessageCleared(
        val id: Int,
    ) : BrowserResult

    /** [pane] is now the active pane. */
    data class Activated(
        val pane: PaneId,
    ) : BrowserResult
}
