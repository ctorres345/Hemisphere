package io.github.ctorres345.hemisphere.core.jobs.trash

import androidx.room.withTransaction
import io.github.ctorres345.hemisphere.core.jobs.MountTask
import io.github.ctorres345.hemisphere.core.jobs.VolumeLocks
import io.github.ctorres345.hemisphere.core.jobs.db.FINISHED
import io.github.ctorres345.hemisphere.core.jobs.db.StateDatabase
import io.github.ctorres345.hemisphere.core.jobs.db.TrashIndexEntity
import io.github.ctorres345.hemisphere.core.jobs.db.savedCursor
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.VolumeId
import javax.inject.Inject

/**
 * The Trash task of the mount scan (architecture §5): rebuilds the volume's rows of the Trash index
 * from its `info/` files, and repairs a crash between a trash job's steps. Under the volume's job
 * lock, so it never sees a running item half done, it reads each info file:
 *
 * - an id an unfinished Trash job claims (saved in its cursor) is left as it is;
 * - an info file whose id folder is missing or empty is deleted with that folder;
 * - an info file of a later version is left alone, unindexed;
 * - every other one becomes a row, without its original path when that is broken or not trusted.
 *
 * The volume's other rows are dropped. Any I/O error has the scan try again later.
 */
internal class TrashScan
    @Inject
    constructor(
        private val database: StateDatabase,
        private val support: TrashSupport,
        private val locks: VolumeLocks,
    ) : MountTask {
        private val index = database.trash()

        override suspend fun onMount(volume: VolumeId): Boolean {
            // A volume that may get Trash once its grant is ready is tried again; one that never can is done.
            val trash = support.existingFor(volume) ?: return !support.mayHoldTrashLater(volume)
            return locks.withVolumes(setOf(volume)) { rescan(volume, trash) }
        }

        private suspend fun rescan(
            volume: VolumeId,
            trash: TrashFolder,
        ): Boolean {
            val claimed = claimedIds(volume)
            val ids = trash.ids()?.minus(claimed.toSet())
            val looks = ids?.map { look(trash, it) }
            val rows = looks?.takeIf { Look.Failed !in it }?.mapNotNull { (it as? Look.Row)?.row }
            if (rows != null) {
                database.withTransaction {
                    index.deleteOnVolumeExcept(volume.value, claimed)
                    index.upsert(rows)
                }
            }
            return rows != null
        }

        /** What one info file says: a row, nothing to index (repaired, or not ours to read), or an I/O error. */
        private suspend fun look(
            trash: TrashFolder,
            id: String,
        ): Look {
            val read = trash.provider.readInfo(trash.infoFile(id))
            val held = trash.provider.entries(trash.idFolder(id))
            return when {
                read == null -> Look.Failed
                read is InfoFile.LaterVersion -> Look.Skip
                held == null -> Look.Failed
                held.isNotEmpty() -> trash.row(id, read, held)?.let(Look::Row) ?: Look.Skip
                else -> if (trash.takeBack(id)) Look.Skip else Look.Failed
            }
        }

        private sealed interface Look {
            data class Row(
                val row: TrashIndexEntity,
            ) : Look

            data object Skip : Look

            data object Failed : Look
        }

        private suspend fun claimedIds(volume: VolumeId): List<String> =
            index
                .unfinishedTrashJobs(FINISHED)
                .mapNotNull { it.savedCursor().trashingId(volume) }
    }

/** The ids the info files name; empty when there is no Trash folder yet, `null` on another error. */
internal suspend fun TrashFolder.ids(): List<String>? =
    provider.entries(info)?.filter { it.kind == Entry.Kind.File }?.mapNotNull { idOf(info.child(it.name)) }
