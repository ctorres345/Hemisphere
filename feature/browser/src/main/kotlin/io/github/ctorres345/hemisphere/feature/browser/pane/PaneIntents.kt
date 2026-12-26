package io.github.ctorres345.hemisphere.feature.browser.pane

import io.github.ctorres345.hemisphere.core.domain.files.FolderLock
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.EntryKey
import io.github.ctorres345.hemisphere.core.model.FolderSort
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.Listing
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.feature.browser.open.OpenAsType
import io.github.ctorres345.hemisphere.feature.browser.selection.SelectionAction
import io.github.ctorres345.hemisphere.feature.browser.selection.SelectionResult

/** What the user can do in one pane. Wrapped in `BrowserIntent.Pane` (architecture §6.1). */
sealed interface PaneIntent {
    /**
     * A tap on [entry], a row of [from]'s listing. While selecting it toggles the row; otherwise a
     * folder opens here and a file opens in another app. Dropped unless [from] is still the open
     * folder. [leaving] is where the user was in the folder they leave, restored when they come back.
     */
    data class OpenEntry(
        val entry: Entry,
        val from: FsPath,
        val leaving: ScrollAnchor?,
    ) : PaneIntent

    /**
     * A tap on the breadcrumb of [folder], shown while [from] was open. It adds to the history, as any
     * open does. Dropped unless [from] is still the open folder. [leaving] is as in [OpenEntry].
     */
    data class OpenCrumb(
        val folder: FsPath,
        val from: FsPath,
        val leaving: ScrollAnchor?,
    ) : PaneIntent

    /** A long-press on [entry], a row of [from]'s listing: starts the selection, or selects a range. */
    data class LongPress(
        val entry: Entry,
        val from: FsPath,
    ) : PaneIntent

    /** Ⓨ on [entry], a row of [from]'s listing: it joins or leaves the selection, which it can start. */
    data class Mark(
        val entry: Entry,
        val from: FsPath,
    ) : PaneIntent

    data object SelectAll : PaneIntent

    data object ClearSelection : PaneIntent

    /**
     * [action] on the selection, from the action bar, or on [entry] alone, from its row's menu, both
     * shown in [from]. Dropped unless [from] is still the open folder (`actionTarget`).
     */
    data class Act(
        val action: SelectionAction,
        val from: FsPath,
        val entry: Entry? = null,
    ) : PaneIntent

    /** Open [entry], a file of [from], as [type], in an app the user picks. Dropped unless [from] is still open. */
    data class OpenAs(
        val entry: Entry,
        val from: FsPath,
        val type: OpenAsType,
    ) : PaneIntent

    /** Sort [from] by [sort] from now on. Dropped unless [from] is still the open folder. */
    data class Sort(
        val sort: FolderSort,
        val from: FsPath,
    ) : PaneIntent

    /**
     * Ask for the name of a new entry of [kind] in [from], with [suggestion] filled in. Dropped unless [from] is
     * still the open folder.
     */
    data class NewEntry(
        val kind: Entry.Kind,
        val from: FsPath,
        val suggestion: String,
    ) : PaneIntent

    /** Show hidden files from now on, or not, in every folder. */
    data class ShowHidden(
        val show: Boolean,
    ) : PaneIntent

    /** The list showed the row [name] that `TabState.reveal` asked for. */
    data class Revealed(
        val name: String,
    ) : PaneIntent

    /** The folder rows of [from] now on screen, whose items are to be counted. */
    data class FoldersShown(
        val folders: List<Entry>,
        val from: FsPath,
    ) : PaneIntent

    /** Clear the selection if there is one, else go back to the previous folder in this pane's history. */
    data object Back : PaneIntent

    /** List the open folder again after an error. */
    data object Retry : PaneIntent
}

/** What can change one pane. Wrapped in `BrowserResult.Pane` and reduced by [reducePane]. */
sealed interface PaneResult {
    /** [folder] was opened from the open folder, where the user was at [leaving]. */
    data class Opened(
        val folder: FsPath,
        val leaving: ScrollAnchor?,
    ) : PaneResult

    /** The top folder was left for the one below it. */
    data object WentBack : PaneResult

    /**
     * Only [readable] volumes are left: folders on any other leave the history, and [home] opens if the
     * open folder was one of them.
     */
    data class VolumesChanged(
        val readable: Set<VolumeId>,
        val home: FsPath,
    ) : PaneResult

    /** Started reading [folder]; [lock] says what Android keeps private there. */
    data class ListingStarted(
        val folder: FsPath,
        val lock: FolderLock,
    ) : PaneResult

    /** The open folder's selection changed. */
    data class Selection(
        val result: SelectionResult,
    ) : PaneResult

    /** The row [name] was shown, so the list is free again. */
    data class Revealed(
        val name: String,
    ) : PaneResult

    /** [child], a folder in [folder], holds [items]; null when that is not known. Dropped if [folder] is not open. */
    data class Counted(
        val folder: FsPath,
        val child: EntryKey,
        val items: Int?,
    ) : PaneResult

    /**
     * A new emission of [folder]'s listing. Dropped if [folder] is no longer open. Selected rows it no
     * longer lists leave the selection.
     */
    data class ListingChanged(
        val folder: FsPath,
        val listing: Listing,
    ) : PaneResult
}
