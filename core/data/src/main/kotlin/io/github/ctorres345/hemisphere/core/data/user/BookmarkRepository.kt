package io.github.ctorres345.hemisphere.core.data.user

import io.github.ctorres345.hemisphere.core.model.Bookmark
import io.github.ctorres345.hemisphere.core.model.FsPath
import kotlinx.coroutines.flow.Flow

/** The user's bookmarks, saved in `user.db` (architecture §8), oldest first. A folder has one at most. */
interface BookmarkRepository {
    /** The bookmarks, then again after every change. Those on a volume that is not mounted are among them. */
    fun observe(): Flow<List<Bookmark>>

    /** Saves [folder] as [name]. False when it has a bookmark already, which stays as it is. */
    suspend fun add(
        folder: FsPath,
        name: String,
    ): Boolean

    suspend fun rename(
        id: Long,
        name: String,
    )

    suspend fun remove(id: Long)
}
