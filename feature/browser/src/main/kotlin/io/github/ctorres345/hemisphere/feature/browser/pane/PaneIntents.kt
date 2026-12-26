package io.github.ctorres345.hemisphere.feature.browser.pane

import io.github.ctorres345.hemisphere.core.domain.files.FolderLock
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.EntryKey
import io.github.ctorres345.hemisphere.core.model.FolderSort
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.Listing
import io.github.ctorres345.hemisphere.core.model.ViewMode
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.feature.browser.open.OpenAsType
import io.github.ctorres345.hemisphere.feature.browser.search.SearchIntent
import io.github.ctorres345.hemisphere.feature.browser.search.SearchResult
import io.github.ctorres345.hemisphere.feature.browser.selection.SelectionAction
import io.github.ctorres345.hemisphere.feature.browser.selection.SelectionResult
import io.github.ctorres345.hemisphere.feature.browser.tabs.TabIntent
import io.github.ctorres345.hemisphere.feature.browser.tabs.TabResult

/** What the user can do in one pane. Wrapped in `BrowserIntent.Pane` (architecture §6.1). */
sealed interface PaneIntent {
    /**
     * A tap on the row of [entry], which is in [from]: the open folder, or any folder for a search result. While
     * selecting it toggles the row; otherwise a folder opens here and a file opens in another app. Dropped unless
     * that row still shows. [leaving] is where the user was in the rows they leave, restored when they come back.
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

    /** A long-press on the row of [entry], which is in [from]: starts the selection, or selects a range. */
    data class LongPress(
        val entry: Entry,
        val from: FsPath,
    ) : PaneIntent

    /** Ⓨ on the row of [entry], which is in [from]: it joins or leaves the selection, which it can start. */
    data class Mark(
        val entry: Entry,
        val from: FsPath,
    ) : PaneIntent

    data object SelectAll : PaneIntent

    data object ClearSelection : PaneIntent

    /**
     * [action] on the selection, from the action bar, where [from] is the open folder, or on [entry] alone, from the
     * menu of its row, where [from] is its folder. Dropped unless that still shows (`actionTarget`). [leaving] is as in
     * [OpenEntry], for an action that opens a folder.
     */
    data class Act(
        val action: SelectionAction,
        val from: FsPath,
        val entry: Entry? = null,
        val leaving: ScrollAnchor? = null,
    ) : PaneIntent

    /** Open [entry], a file of [from], as [type], in an app the user picks. Dropped unless [from] is still open. */
    data class OpenAs(
        val entry: Entry,
        val from: FsPath,
        val type: OpenAsType,
    ) : PaneIntent

    /** Show [from] as a list or a grid from now on. Dropped unless it is still the open folder. */
    data class View(
        val view: ViewMode,
        val from: FsPath,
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

    /** Bookmark [folder]. Dropped unless it is still the open one. */
    data class AddBookmark(
        val folder: FsPath,
    ) : PaneIntent

    /** Remove the bookmark of the open folder, which is not there any more. */
    data object RemoveBookmark : PaneIntent

    /** Show hidden files from now on, or not, in every folder. */
    data class ShowHidden(
        val show: Boolean,
    ) : PaneIntent

    /** What the user did in this pane's search, or to open it. */
    data class Search(
        val intent: SearchIntent,
    ) : PaneIntent

    /** Do [intent] with the pane's tabs. This one goes back to [leaving] when it shows again, as in [OpenEntry]. */
    data class Tab(
        val intent: TabIntent,
        val leaving: ScrollAnchor? = null,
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

    /**
     * Clear the selection if there is one, else close the search if there is one, else go back to the previous folder
     * in this pane's history.
     */
    data object Back : PaneIntent

    /** List the open folder again after an error. */
    data object Retry : PaneIntent

    /** Ask for the password of the locked archive that is open. */
    data object EnterPassword : PaneIntent
}

/** What can change one pane. Wrapped in `BrowserResult.Pane` and reduced by [reducePane]. */
sealed interface PaneResult {
    /**
     * [folder] was opened from the rows shown, where the user was at [leaving], to go to its row [reveal] if any.
     */
    data class Opened(
        val folder: FsPath,
        val leaving: ScrollAnchor?,
        val reveal: String? = null,
    ) : PaneResult

    /** The search was closed or, without one, the top folder was left for the one below it. */
    data object WentBack : PaneResult

    /**
     * Only [readable] volumes are left: folders on any other leave the history, and [home] opens if the
     * open folder was one of them.
     */
    data class VolumesChanged(
        val readable: Set<VolumeId>,
        val home: FsPath,
    ) : PaneResult

    /** The archive that [volume] is the inside of is not there any more: as when its volume went, [home] opens. */
    data class ArchiveGone(
        val volume: VolumeId,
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

    /** The open folder's search opened or changed. */
    data class Search(
        val result: SearchResult,
    ) : PaneResult

    /** The pane's tabs changed, or which one shows. */
    data class Tab(
        val result: TabResult,
    ) : PaneResult

    /** The row [name] was shown, so the list is free again. */
    data class Revealed(
        val name: String,
    ) : PaneResult

    /**
     * [child], a folder in [folder], holds [items]; null when that is not known. Dropped if [folder] is not open.
     */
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
