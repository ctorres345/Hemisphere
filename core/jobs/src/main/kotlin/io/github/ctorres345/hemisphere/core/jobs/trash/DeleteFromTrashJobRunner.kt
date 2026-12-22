package io.github.ctorres345.hemisphere.core.jobs.trash

import io.github.ctorres345.hemisphere.core.fs.VolumeRepository
import io.github.ctorres345.hemisphere.core.jobs.JobContext
import io.github.ctorres345.hemisphere.core.jobs.JobCursor
import io.github.ctorres345.hemisphere.core.jobs.JobRecord
import io.github.ctorres345.hemisphere.core.jobs.JobRunner
import io.github.ctorres345.hemisphere.core.jobs.JobVolumes
import io.github.ctorres345.hemisphere.core.jobs.VolumeLocks
import io.github.ctorres345.hemisphere.core.jobs.db.StateDatabase
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.JobRequest
import javax.inject.Inject

/**
 * Deletes Trash items for good: chosen ones, or a volume's whole Trash ([TrashRequests]). It takes only
 * paths of the form `.Trash-hemisphere/files/<id>` and refuses every other one, so a request can never
 * reach the user's own files (architecture §5). An item that is already gone counts as deleted.
 */
internal class DeleteFromTrashJobRunner
    @Inject
    constructor(
        private val volumes: VolumeRepository,
        private val locks: VolumeLocks,
        private val support: TrashSupport,
        database: StateDatabase,
    ) : JobRunner {
        private val index = database.trash()

        override suspend fun run(job: JobContext) {
            val places = TrashRequests.places(job.request)
            job.eachTrashItem(places, JobVolumes(volumes, job.request), "Nothing could be deleted") { step ->
                when (val deleted = deleteOne(step.place)) {
                    is FsResult.Ok -> ItemEnd.Done
                    is FsResult.Err -> ItemEnd.Failed(step.place, deleted.error)
                }
            }
        }

        /** Tidies up after an item whose entry was gone when the job stopped, but not yet its info file or row. */
        override suspend fun cancelled(
            request: JobRequest,
            cursor: JobCursor,
        ): List<JobRecord> {
            val place = TrashRequests.places(request).getOrNull(cursor.lastItem?.toIntOrNull() ?: 0)
            val id = place?.trashId()
            val trash = place?.let { support.existingFor(it.volume) }
            if (id != null && trash != null) {
                locks.withVolumes(setOf(place.volume)) { trash.tidy(id, index) }
            }
            return emptyList()
        }

        private suspend fun deleteOne(place: FsPath): FsResult<Unit> {
            val id = place.trashId()
            volumes.awaitVolume(place.volume)
            val trash = support.existingFor(place.volume)
            return if (id == null || trash == null) {
                FsResult.Err(FsError.Unsupported)
            } else {
                locks.withVolumes(setOf(place.volume)) { trash.deleteForever(id, index) }
            }
        }
    }
