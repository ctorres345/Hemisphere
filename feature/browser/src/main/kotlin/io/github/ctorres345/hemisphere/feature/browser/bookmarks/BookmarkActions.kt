package io.github.ctorres345.hemisphere.feature.browser.bookmarks

import android.database.SQLException
import io.github.ctorres345.hemisphere.core.domain.bookmarks.AddBookmarkUseCase
import io.github.ctorres345.hemisphere.core.domain.bookmarks.RemoveBookmarkUseCase
import io.github.ctorres345.hemisphere.core.domain.bookmarks.RenameBookmarkUseCase
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.feature.browser.rename.NameIntent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** The part of `BrowserViewModel` that changes the bookmarks. The list of them follows what is saved. */
internal class BookmarkActions(
    private val scope: CoroutineScope,
    private val addBookmark: AddBookmarkUseCase,
    private val renameBookmark: RenameBookmarkUseCase,
    private val removeBookmark: RemoveBookmarkUseCase,
    private val state: () -> BookmarksState,
    private val emit: (BookmarkResult) -> Unit,
) {
    fun add(folder: FsPath) =
        save {
            val name = folder.name.orEmpty()
            val added = addBookmark(folder)
            emit(BookmarkResult.Told(if (added) BookmarkNotice.Added(name) else BookmarkNotice.AddedBefore(name)))
        }

    /** Removes the bookmark of [folder], if it has one. */
    fun removeOf(folder: FsPath) {
        state().of(folder)?.let { save { removeBookmark(it) } }
    }

    fun onIntent(intent: BookmarkIntent) {
        when (intent) {
            is BookmarkIntent.AskName -> emit(BookmarkResult.Renaming(BookmarkDialog(intent.bookmark)))
            is BookmarkIntent.Naming -> onNaming(intent.intent)
            is BookmarkIntent.Remove -> save { removeBookmark(intent.bookmark) }
        }
    }

    private fun onNaming(intent: NameIntent) {
        val dialog = state().renaming ?: return
        when (intent) {
            is NameIntent.Edit -> {
                emit(BookmarkResult.Renaming(dialog.copy(name = intent.name)))
            }

            NameIntent.Confirm -> {
                if (dialog.problem != null) return
                emit(BookmarkResult.Renaming(null))
                save { renameBookmark(dialog.bookmark, dialog.name) }
            }

            NameIntent.Dismiss -> {
                emit(BookmarkResult.Renaming(null))
            }
        }
    }

    private fun save(write: suspend () -> Unit) {
        scope.launch {
            try {
                write()
            } catch (ignored: SQLException) {
                emit(BookmarkResult.Told(BookmarkNotice.NotSaved))
            }
        }
    }
}
