package io.github.ctorres345.hemisphere.core.domain.bookmarks

import io.github.ctorres345.hemisphere.core.data.user.BookmarkRepository
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.isSamePlaceAs
import kotlinx.coroutines.flow.first
import javax.inject.Inject

/**
 * Bookmarks a folder under its own name. False when it has a bookmark already, which keeps the name the user gave it.
 * The root of a volume is in Places as it is, so it gets none.
 */
class AddBookmarkUseCase
    @Inject
    constructor(
        private val bookmarks: BookmarkRepository,
        private val observeBookmarks: ObserveBookmarksUseCase,
    ) {
        suspend operator fun invoke(folder: FsPath): Boolean {
            val name = folder.name
            // The repository knows the paths as they were saved, which can be on another volume than they are now.
            val hasOne = observeBookmarks().first().any { it.folder.isSamePlaceAs(folder) }
            return name != null && !hasOne && bookmarks.add(folder, name)
        }
    }
