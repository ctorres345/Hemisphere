package io.github.ctorres345.hemisphere.core.domain.files

import io.github.ctorres345.hemisphere.core.fs.VolumeRepository
import io.github.ctorres345.hemisphere.core.jobs.JobQueue
import io.github.ctorres345.hemisphere.core.model.EnqueueResult
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.JobId
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobRequest
import javax.inject.Inject

/**
 * Queues the packing of files and folders into one new zip (architecture §4 "Compress"). As for a new folder, a name
 * that is refused or taken is told here, before anything is queued, so the name dialog can show it. A name taken
 * later is a conflict of the job.
 */
class CompressEntriesUseCase
    @Inject
    constructor(
        private val jobs: JobQueue,
        private val volumes: VolumeRepository,
    ) {
        /** Packs [sources], at least one, into the zip called [name] in [destination]. */
        suspend operator fun invoke(
            sources: List<FsPath>,
            destination: FsPath,
            name: String,
        ): CompressEntriesResult {
            volumes.refusalOf(destination.child(name))?.let { return CompressEntriesResult.Failed(it) }
            return when (
                val result =
                    jobs.enqueue(
                        JobRequest(JobKind.Compress, sources, destination, newName = name),
                    )
            ) {
                is EnqueueResult.Accepted -> CompressEntriesResult.Queued(result.id)
                EnqueueResult.InUse -> CompressEntriesResult.InUse
            }
        }
    }

/** What [CompressEntriesUseCase] did. */
sealed interface CompressEntriesResult {
    data class Queued(
        val id: JobId,
    ) : CompressEntriesResult

    /** A job that is not finished uses one of the sources, or makes the same zip ("In use by a job"). */
    data object InUse : CompressEntriesResult

    /** Nothing was queued: `InvalidName`, `AlreadyExists`, or why the volume could not be read. */
    data class Failed(
        val error: FsError,
    ) : CompressEntriesResult
}
