package io.github.ctorres345.hemisphere.core.data.user

import io.github.ctorres345.hemisphere.core.model.FolderSort
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.ViewMode
import io.github.ctorres345.hemisphere.core.model.encode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

internal class RoomFolderViewRepository(
    private val dao: FolderViewDao,
) : FolderViewRepository {
    override fun observe(folder: FsPath): Flow<FolderSort> =
        saved(folder)
            .map { it?.toSort() ?: FolderSort.DEFAULT }
            .distinctUntilChanged()

    override suspend fun setSort(
        folder: FsPath,
        sort: FolderSort,
    ) = change(folder) { it.copy(sortField = sort.field.name, descending = sort.descending) }

    override fun observeView(folder: FsPath): Flow<ViewMode?> =
        saved(folder)
            .map { row -> ViewMode.entries.firstOrNull { it.name == row?.viewMode } }
            .distinctUntilChanged()

    override suspend fun setView(
        folder: FsPath,
        view: ViewMode,
    ) = change(folder) { it.copy(viewMode = view.name) }

    private fun saved(folder: FsPath): Flow<FolderViewEntity?> = dao.observe(folder.key.encode(), folder.lookup())

    private suspend fun change(
        folder: FsPath,
        choice: (FolderViewEntity) -> FolderViewEntity,
    ) = dao.change(NOTHING_CHOSEN.copy(entryKey = folder.key.encode(), pathLookup = folder.lookup()), choice)

    private fun FolderViewEntity.toSort(): FolderSort =
        FolderSort(
            field = FolderSort.Field.entries.firstOrNull { it.name == sortField } ?: FolderSort.Field.Name,
            descending = descending,
        )

    /** The path text without its ref, which stays the same when the provider refreshes the ref. */
    private fun FsPath.lookup(): String = withoutRef().encode()

    private companion object {
        val NOTHING_CHOSEN =
            FolderViewEntity(
                entryKey = "",
                pathLookup = "",
                sortField = FolderSort.DEFAULT.field.name,
                descending = FolderSort.DEFAULT.descending,
            )
    }
}
