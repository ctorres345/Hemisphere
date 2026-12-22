package io.github.ctorres345.hemisphere.core.jobs.trash

import io.github.ctorres345.hemisphere.core.jobs.db.TrashDao
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

/**
 * Sends one entry to its volume's Trash (architecture §5 "Order"): write `info/<id>.trashinfo`, make
 * `files/<id>/`, move the entry into it, index it. For a Trash job's items and for the file a conflict's
 * Replace removes. The caller holds the volume's job lock. Never a permanent delete.
 */
internal class TrashMover(
    private val index: TrashDao,
    private val now: () -> LocalDateTime,
    private val newId: () -> String,
) {
    /**
     * An earlier run of this item stopped between its steps: when the entry is already in its id
     * folder, the item is done; when it is surely not, what it made is taken back and the item
     * starts again (`null`). On any doubt (an I/O error, an id folder that holds something else)
     * the item fails and its files stay for the mount scan.
     */
    suspend fun settle(
        trash: TrashFolder,
        id: String,
        root: FsPath,
    ): FsResult<String>? =
        when (val moved = trash.provider.stat(trash.idFolder(id).child(root.name.orEmpty()))) {
            is FsResult.Ok -> {
                val info = trash.provider.readInfo(trash.infoFile(id))?.getOrNull()
                FsResult.Ok(id).also { trash.remember(id, info?.path ?: root.segments, info?.deletedAt ?: now()) }
            }

            is FsResult.Err -> {
                when {
                    moved.error != FsError.NotFound -> moved
                    trash.takeBack(id) -> null
                    else -> FsResult.Err(FsError.Io("the Trash id folder is not empty"))
                }
            }
        }

    /**
     * Sends [root] to [trash]; its new id on success. [claim] saves the id before anything is made under
     * it. A failed step takes back what this call made, and [root] stays where it was.
     */
    suspend fun trash(
        trash: TrashFolder,
        root: FsPath,
        claim: suspend (String) -> Unit,
    ): FsResult<String> =
        with(trash) {
            val id = freeId() ?: return@with FsResult.Err(FsError.Io("no free id"))
            claim(id)
            val deletedAt = now().truncatedTo(ChronoUnit.SECONDS)
            val info = TrashInfo(root.segments, deletedAt).text().toByteArray(Charsets.UTF_8)
            val written = provider.writeNew(infoFile(id), info)
            val moved = if (written is FsResult.Err) written else moveInto(id, root)
            // A failed move may still have left the entry in its id folder: then it is trashed. When
            // the folder cannot be read, its files stay for the mount scan.
            val held = if (moved is FsResult.Err) provider.entries(idFolder(id)) else null
            when {
                moved !is FsResult.Err || held?.isNotEmpty() == true -> {
                    FsResult.Ok(id).also { remember(id, root.segments, deletedAt) }
                }

                held == null -> {
                    moved
                }

                else -> {
                    moved.also { takeBack(id) }
                }
            }
        }

    private suspend fun TrashFolder.moveInto(
        id: String,
        root: FsPath,
    ): FsResult<Unit> =
        when (val folder = provider.createDirectory(idFolder(id))) {
            is FsResult.Err -> {
                folder
            }

            is FsResult.Ok -> {
                when (val moved = provider.move(root, idFolder(id).child(root.name.orEmpty()))) {
                    is FsResult.Err -> moved
                    is FsResult.Ok -> FsResult.Ok(Unit)
                }
            }
        }

    /** A new id no info file or id folder uses yet; `null` when [ID_TRIES] ids are all taken. */
    private suspend fun TrashFolder.freeId(): String? =
        generateSequence { newId() }
            .take(ID_TRIES)
            .firstOrNull { id ->
                provider.stat(infoFile(id)).isNotFound() && provider.stat(idFolder(id)).isNotFound()
            }

    private suspend fun TrashFolder.remember(
        id: String,
        path: List<String>,
        at: LocalDateTime,
    ) {
        index.upsert(listOf(trashRow(root, id, TrashInfo(path, at))))
    }

    private companion object {
        const val ID_TRIES = 8
    }
}
