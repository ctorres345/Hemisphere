package io.github.ctorres345.hemisphere.feature.browser.bookmarks

import io.github.ctorres345.hemisphere.feature.browser.BrowserMessage
import io.github.ctorres345.hemisphere.feature.browser.BrowserUiState
import io.github.ctorres345.hemisphere.feature.browser.withMessage

/** Pure: no I/O, no coroutines, no clock. */
internal fun reduceBookmarks(
    state: BrowserUiState,
    result: BookmarkResult,
): BrowserUiState =
    when (result) {
        is BookmarkResult.Listed -> state.copy(bookmarks = state.bookmarks.copy(saved = result.saved))
        is BookmarkResult.CommonFound -> state.copy(bookmarks = state.bookmarks.copy(common = result.common))
        is BookmarkResult.Renaming -> state.copy(bookmarks = state.bookmarks.copy(renaming = result.dialog))
        is BookmarkResult.Told -> state.withMessage(BrowserMessage.Kind.Bookmark(result.notice))
    }
