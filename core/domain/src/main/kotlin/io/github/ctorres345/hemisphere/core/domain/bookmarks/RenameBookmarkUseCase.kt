package io.github.ctorres345.hemisphere.core.domain.bookmarks

import io.github.ctorres345.hemisphere.core.data.user.BookmarkRepository
import io.github.ctorres345.hemisphere.core.model.Bookmark
import javax.inject.Inject

/** Changes the name a bookmark shows. Its folder keeps its own. */
class RenameBookmarkUseCase
    @Inject
    constructor(
        private val bookmarks: BookmarkRepository,
    ) {
        suspend operator fun invoke(
            bookmark: Bookmark,
            name: String,
        ) = bookmarks.rename(bookmark.id, name.trim())
    }
