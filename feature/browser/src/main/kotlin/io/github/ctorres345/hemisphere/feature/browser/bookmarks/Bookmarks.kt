package io.github.ctorres345.hemisphere.feature.browser.bookmarks

import io.github.ctorres345.hemisphere.core.domain.files.CommonFolder
import io.github.ctorres345.hemisphere.core.model.Bookmark
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.isSamePlaceAs
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneIntent
import io.github.ctorres345.hemisphere.feature.browser.pane.TabState
import io.github.ctorres345.hemisphere.feature.browser.rename.NameIntent
import io.github.ctorres345.hemisphere.feature.browser.rename.NameProblem
import io.github.ctorres345.hemisphere.feature.browser.selection.SelectionAction
import io.github.ctorres345.hemisphere.feature.browser.selection.actionTarget
import io.github.ctorres345.hemisphere.feature.browser.selection.isReadOnly

/**
 * The folders Places lists: the user's bookmarks, [saved], and the [common] folders that exist. [renaming] is the open
 * dialog for a bookmark's name, if any.
 */
data class BookmarksState(
    val saved: List<Bookmark> = emptyList(),
    val common: Map<CommonFolder, FsPath> = emptyMap(),
    val renaming: BookmarkDialog? = null,
) {
    /** The bookmark of [folder], if it has one. */
    fun of(folder: FsPath): Bookmark? = saved.firstOrNull { it.folder.isSamePlaceAs(folder) }
}

/** The open dialog that names [bookmark], with [name] typed so far. */
data class BookmarkDialog(
    val bookmark: Bookmark,
    val name: String = bookmark.name,
) {
    /** What is wrong with [name]; null when it can be saved. It names no file, so any text will do. */
    val problem: NameProblem?
        get() =
            when {
                name.isBlank() -> NameProblem.Empty
                name.length > MAX_NAME_LENGTH -> NameProblem.TooLong
                else -> null
            }
}

private const val MAX_NAME_LENGTH = 255

/** What the user can do with a bookmark in Places. Wrapped in `BrowserIntent.Bookmark`. */
sealed interface BookmarkIntent {
    data class AskName(
        val bookmark: Bookmark,
    ) : BookmarkIntent

    /** What the user did in the dialog [AskName] opened. */
    data class Naming(
        val intent: NameIntent,
    ) : BookmarkIntent

    data class Remove(
        val bookmark: Bookmark,
    ) : BookmarkIntent
}

/** What can change the bookmarks shown. Wrapped in `BrowserResult.Bookmark`. */
sealed interface BookmarkResult {
    data class Listed(
        val saved: List<Bookmark>,
    ) : BookmarkResult

    data class CommonFound(
        val common: Map<CommonFolder, FsPath>,
    ) : BookmarkResult

    /** The dialog opened, its text changed, or it closed: null. */
    data class Renaming(
        val dialog: BookmarkDialog?,
    ) : BookmarkResult

    /** Something to tell the user. */
    data class Told(
        val notice: BookmarkNotice,
    ) : BookmarkResult
}

/** What a message about bookmarks says. */
sealed interface BookmarkNotice {
    data class Added(
        val folderName: String,
    ) : BookmarkNotice

    /** The folder has a bookmark already. */
    data class AddedBefore(
        val folderName: String,
    ) : BookmarkNotice

    /** The change could not be saved, as when the device's storage is full. */
    data object NotSaved : BookmarkNotice

    /** The user chose [bookmarkName], whose card or drive is out. */
    data class CardOut(
        val bookmarkName: String,
    ) : BookmarkNotice
}

/** The folder [intent] bookmarks: that of a row, or the open one. Null for any other intent, or a tap to drop. */
internal fun TabState.bookmarkedBy(intent: PaneIntent): FsPath? =
    when {
        intent is PaneIntent.Act && intent.action == SelectionAction.AddBookmark -> {
            actionTarget(intent)?.items?.singleOrNull()?.path
        }

        intent is PaneIntent.AddBookmark && intent.folder == folder && !isReadOnly -> {
            folder
        }

        else -> {
            null
        }
    }
