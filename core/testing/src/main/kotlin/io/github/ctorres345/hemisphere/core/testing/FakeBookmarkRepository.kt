package io.github.ctorres345.hemisphere.core.testing

import io.github.ctorres345.hemisphere.core.data.user.BookmarkRepository
import io.github.ctorres345.hemisphere.core.model.Bookmark
import io.github.ctorres345.hemisphere.core.model.FsPath
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** Bookmarks held in memory, by the folder's name. Its flow never ends, like the real one. */
class FakeBookmarkRepository : BookmarkRepository {
    private val saved = MutableStateFlow<List<Bookmark>>(emptyList())
    private var lastId = 0L

    override fun observe(): Flow<List<Bookmark>> = saved

    override suspend fun add(
        folder: FsPath,
        name: String,
    ): Boolean {
        val path = folder.withoutRef()
        if (saved.value.any { it.folder == path }) return false
        saved.update { it + Bookmark(++lastId, path, name) }
        return true
    }

    override suspend fun rename(
        id: Long,
        name: String,
    ) = saved.update { list -> list.map { if (it.id == id) it.copy(name = name) else it } }

    override suspend fun remove(id: Long) = saved.update { list -> list.filterNot { it.id == id } }
}
