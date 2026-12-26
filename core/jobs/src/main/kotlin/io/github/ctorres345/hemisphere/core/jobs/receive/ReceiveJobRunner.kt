package io.github.ctorres345.hemisphere.core.jobs.receive

import io.github.ctorres345.hemisphere.core.fs.IoDispatcher
import io.github.ctorres345.hemisphere.core.fs.ReceivedFiles
import io.github.ctorres345.hemisphere.core.fs.VolumeRepository
import io.github.ctorres345.hemisphere.core.jobs.JobContext
import io.github.ctorres345.hemisphere.core.jobs.JobCursor
import io.github.ctorres345.hemisphere.core.jobs.JobFailedException
import io.github.ctorres345.hemisphere.core.jobs.JobRecord
import io.github.ctorres345.hemisphere.core.jobs.JobRunner
import io.github.ctorres345.hemisphere.core.jobs.conflict.OldFiles
import io.github.ctorres345.hemisphere.core.jobs.copy.CopySizes
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyTuning
import io.github.ctorres345.hemisphere.core.jobs.copy.CountedCopy
import io.github.ctorres345.hemisphere.core.jobs.copy.awaitProvider
import io.github.ctorres345.hemisphere.core.jobs.copy.discardTempIfMounted
import io.github.ctorres345.hemisphere.core.jobs.orFail
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.JobRequest
import kotlinx.coroutines.CoroutineDispatcher
import javax.inject.Inject

/**
 * Saves files that another app sent into the destination (architecture §4 "Receive"). It is a copy whose source is
 * that app ([ReceivedProvider]), so temp files, conflicts, the size and space checks, pause and Undo are the copy's.
 */
internal class ReceiveJobRunner(
    private val volumes: VolumeRepository,
    private val oldFiles: OldFiles,
    private val received: ReceivedFiles,
    private val ioDispatcher: CoroutineDispatcher,
    sizes: CopySizes,
) : JobRunner {
    private val copy = CountedCopy(volumes, oldFiles, ioDispatcher, sizes.chunk, sizes.checkpoint)

    @Inject
    constructor(
        volumes: VolumeRepository,
        oldFiles: OldFiles,
        received: ReceivedFiles,
        @IoDispatcher ioDispatcher: CoroutineDispatcher,
    ) : this(volumes, oldFiles, received, ioDispatcher, CopySizes(CopyTuning.CHUNK_SIZE, CopyTuning.CHECKPOINT_BYTES))

    override suspend fun run(job: JobContext) {
        val destination = job.request.destination ?: throw JobFailedException(INCOMPLETE)
        val files = ReceivedSources.of(job.request) ?: throw JobFailedException(INCOMPLETE)
        val target = volumes.awaitProvider(destination.volume).orFail()
        val source = FsResult.Ok(ReceivedProvider(files, received, ioDispatcher))
        copy.run(job, destination, target) { source }.end()
    }

    override suspend fun discard(
        request: JobRequest,
        cursor: JobCursor,
    ) = volumes.discardTempIfMounted(cursor)

    override suspend fun cancelled(
        request: JobRequest,
        cursor: JobCursor,
    ): List<JobRecord> {
        discard(request, cursor)
        return oldFiles.unfinished(cursor)
    }

    private companion object {
        const val INCOMPLETE = "The job does not say what to save, or where"
    }
}
