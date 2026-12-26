package io.github.ctorres345.hemisphere.core.jobs.copy

import io.github.ctorres345.hemisphere.core.archive.ArchiveOpener
import io.github.ctorres345.hemisphere.core.fs.IoDispatcher
import io.github.ctorres345.hemisphere.core.fs.VolumeRepository
import io.github.ctorres345.hemisphere.core.jobs.JobContext
import io.github.ctorres345.hemisphere.core.jobs.JobCursor
import io.github.ctorres345.hemisphere.core.jobs.JobFailedException
import io.github.ctorres345.hemisphere.core.jobs.JobRecord
import io.github.ctorres345.hemisphere.core.jobs.JobRunner
import io.github.ctorres345.hemisphere.core.jobs.conflict.OldFiles
import io.github.ctorres345.hemisphere.core.jobs.extract.SourceArchives
import io.github.ctorres345.hemisphere.core.jobs.extract.TempWatch
import io.github.ctorres345.hemisphere.core.jobs.orFail
import io.github.ctorres345.hemisphere.core.model.JobRequest
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * Copies the request's roots into its destination (architecture §4 "Copy", "Temp files", "Pause").
 * The walk is in [CopyWalk], one file in [FileCopy], the totals and space check in [CountedCopy]. A
 * destination volume that cannot be reached fails the job; a source volume that cannot be reached
 * fails only its roots. Roots inside an archive are taken out of it ([SourceArchives]).
 */
internal class CopyJobRunner(
    private val volumes: VolumeRepository,
    private val oldFiles: OldFiles,
    private val archives: ArchiveOpener,
    private val ioDispatcher: CoroutineDispatcher,
    chunkSize: Int,
    checkpointBytes: Long,
) : JobRunner {
    private val copy = CountedCopy(volumes, oldFiles, ioDispatcher, chunkSize, checkpointBytes)

    @Inject
    constructor(
        volumes: VolumeRepository,
        oldFiles: OldFiles,
        archives: ArchiveOpener,
        @IoDispatcher ioDispatcher: CoroutineDispatcher,
    ) : this(volumes, oldFiles, archives, ioDispatcher, CopyTuning.CHUNK_SIZE, CopyTuning.CHECKPOINT_BYTES)

    override suspend fun run(job: JobContext) {
        val destination = job.request.destination ?: throw JobFailedException(NO_DESTINATION)
        val target = volumes.awaitProvider(destination.volume).orFail()
        val watched = TempWatch(job)
        val sources =
            SourceArchives(
                volumes,
                archives,
                job.request.roots,
                currentCoroutineContext().job,
            ) { watched.written(target) }
        try {
            val walk = copy.run(watched, destination, target) { sources.providerFor(it) }
            val leftOut = sources.leftOut()
            if (leftOut.isNotEmpty()) walk.record(leftOut)
            walk.end()
        } finally {
            withContext(NonCancellable + ioDispatcher) { sources.close() }
        }
    }

    /** Deletes the temp file a cancelled copy left, as its cursor saved it. */
    override suspend fun discard(
        request: JobRequest,
        cursor: JobCursor,
    ) = volumes.discardTempIfMounted(cursor)

    /** As [discard], with the records of a Replace the job stopped in the middle of. */
    override suspend fun cancelled(
        request: JobRequest,
        cursor: JobCursor,
    ): List<JobRecord> {
        discard(request, cursor)
        return oldFiles.unfinished(cursor)
    }

    private companion object {
        const val NO_DESTINATION = "A copy needs a destination folder"
    }
}
