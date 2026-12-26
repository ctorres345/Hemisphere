package io.github.ctorres345.hemisphere.core.data.user

import io.github.ctorres345.hemisphere.core.model.Bookmark
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.decodeFsPath
import io.github.ctorres345.hemisphere.core.model.encode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

internal class RoomBookmarkRepository(
    private val dao: BookmarkDao,
) : BookmarkRepository {
    override fun observe(): Flow<List<Bookmark>> = dao.observe().map { rows -> rows.mapNotNull { it.toBookmark() } }

    override suspend fun add(
        folder: FsPath,
        name: String,
    ): Boolean {
        val path = folder.withoutRef()
        val row = BookmarkEntity(pathKey = path.key.encode(), path = path.encode(), name = name)
        return dao.insert(row) != NOT_INSERTED
    }

    override suspend fun rename(
        id: Long,
        name: String,
    ) = dao.rename(id, name)

    override suspend fun remove(id: Long) = dao.delete(id)

    /** Null for a path this version of the app cannot read. */
    private fun BookmarkEntity.toBookmark(): Bookmark? =
        (decodeFsPath(path) as? FsResult.Ok)?.let { Bookmark(id, it.value, name) }

    private companion object {
        /** What Room returns for a row that `OnConflictStrategy.IGNORE` left out. */
        const val NOT_INSERTED = -1L
    }
}
