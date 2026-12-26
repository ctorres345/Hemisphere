package io.github.ctorres345.hemisphere.core.domain.bookmarks

import io.github.ctorres345.hemisphere.core.data.user.BookmarkRepository
import io.github.ctorres345.hemisphere.core.model.Bookmark
import javax.inject.Inject

/** Removes a bookmark. Its folder stays. */
class RemoveBookmarkUseCase
    @Inject
    constructor(
        private val bookmarks: BookmarkRepository,
    ) {
        suspend operator fun invoke(bookmark: Bookmark) = bookmarks.remove(bookmark.id)
    }
