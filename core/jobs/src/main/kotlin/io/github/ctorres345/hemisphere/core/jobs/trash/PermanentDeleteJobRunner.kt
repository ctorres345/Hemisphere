package io.github.ctorres345.hemisphere.core.jobs.trash

import io.github.ctorres345.hemisphere.core.fs.VolumeRepository
import io.github.ctorres345.hemisphere.core.jobs.JobContext
import io.github.ctorres345.hemisphere.core.jobs.JobCursor
import io.github.ctorres345.hemisphere.core.jobs.JobFailedException
import io.github.ctorres345.hemisphere.core.jobs.JobRecord
import io.github.ctorres345.hemisphere.core.jobs.JobRunner
import io.github.ctorres345.hemisphere.core.jobs.JobVolumes
import io.github.ctorres345.hemisphere.core.jobs.RecordType
import io.github.ctorres345.hemisphere.core.jobs.VolumeLocks
import io.github.ctorres345.hemisphere.core.jobs.describe
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import javax.inject.Inject

/**
 * Deletes each root for good, for volumes without Trash (architecture §5). It refuses the volume
 * root and the app's own Trash folder. Each root is one `provider.delete`, which never follows a
 * link: a link goes as a link and its target is untouched (the provider's contract). A root that is
 * already gone counts as deleted.
 */
internal class PermanentDeleteJobRunner
    @Inject
    constructor(
        private val volumes: VolumeRepository,
        private val locks: VolumeLocks,
    ) : JobRunner {
        override suspend fun run(job: JobContext) {
            val roots = job.request.roots
            val start = job.cursor.lastItem?.toIntOrNull() ?: 0
            var progress = job.savedProgress.copy(itemsTotal = roots.size.toLong())
            val jobVolumes = JobVolumes(volumes, job.request)
            var deleted = 0
            var firstError: FsError? = null
            for (index in start until roots.size) {
                val root = roots[index]
                job.progress(progress, root)
                val result = deleteOne(root, jobVolumes)
                progress = progress.copy(itemsDone = progress.itemsDone + 1)
                val records =
                    if (result is FsResult.Err) {
                        if (firstError == null) firstError = result.error
                        listOf(JobRecord(RecordType.Failure, root, describe(result.error)))
                    } else {
                        deleted++
                        emptyList()
                    }
                job.itemFinished(JobCursor(lastItem = (index + 1).toString()), progress, records)
            }
            val error = firstError
            if (deleted == 0 && error != null && start == 0) {
                throw JobFailedException("Nothing could be deleted: ${describe(error)}")
            }
        }

        private suspend fun deleteOne(
            root: FsPath,
            jobVolumes: JobVolumes,
        ): FsResult<Unit> {
            if (root.isRootOrTrash()) return FsResult.Err(FsError.Unsupported)
            volumes.awaitVolume(root.volume)
            val result =
                when (val found = volumes.providerFor(root.volume)) {
                    is FsResult.Ok -> locks.withVolumes(setOf(root.volume)) { found.value.delete(root) }
                    is FsResult.Err -> found
                }
            // A pulled card answers NotFound too, which must not count as deleted.
            if (result is FsResult.Err) jobVolumes.pauseIfGone(result.error)
            return if (result.isNotFound()) FsResult.Ok(Unit) else result
        }
    }
