package io.github.ctorres345.hemisphere.core.jobs.copy

import io.github.ctorres345.hemisphere.core.fs.FileSystemProvider
import io.github.ctorres345.hemisphere.core.fs.IoDispatcher
import io.github.ctorres345.hemisphere.core.fs.VolumeRepository
import io.github.ctorres345.hemisphere.core.jobs.JobContext
import io.github.ctorres345.hemisphere.core.jobs.JobCursor
import io.github.ctorres345.hemisphere.core.jobs.JobFailedException
import io.github.ctorres345.hemisphere.core.jobs.JobRunner
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.JobRequest
import io.github.ctorres345.hemisphere.core.model.VolumeId
import kotlinx.coroutines.CoroutineDispatcher
import javax.inject.Inject

/**
 * Copies the request's roots into its destination (architecture §4 "Copy", "Temp files", "Pause").
 * The walk is in [CopyWalk], one file in [FileCopy]. A destination volume that cannot be reached
 * fails the job; a source volume that cannot be reached fails only its roots.
 *
 * [chunkSize] is the buffer of one read and write; every [checkpointBytes] of one file the sink is
 * flushed and `bytesDone` saved, so a killed copy resumes close to where it was.
 */
internal class CopyJobRunner(
    private val volumes: VolumeRepository,
    private val ioDispatcher: CoroutineDispatcher,
    private val chunkSize: Int,
    private val checkpointBytes: Long,
) : JobRunner {
    @Inject
    constructor(
        volumes: VolumeRepository,
        @IoDispatcher ioDispatcher: CoroutineDispatcher,
    ) : this(volumes, ioDispatcher, CHUNK_SIZE, CHECKPOINT_BYTES)

    override suspend fun run(job: JobContext) {
        val destination = job.request.destination ?: throw JobFailedException(NO_DESTINATION)
        val target =
            when (val found = provider(destination.volume)) {
                is FsResult.Ok -> found.value
                is FsResult.Err -> throw JobFailedException(describe(found.error))
            }
        val files = FileCopy(job.id, target, ioDispatcher, chunkSize, checkpointBytes)
        val walk = CopyWalk(job, target, files)
        job.request.roots.forEachIndexed { index, root ->
            walk.root(index, root, destination) { provider(root.volume) }
        }
        walk.end()
    }

    /** Deletes the temp file a cancelled copy left, as its cursor saved it. */
    override suspend fun discard(
        request: JobRequest,
        cursor: JobCursor,
    ) {
        val temp = cursor.tempPath ?: return
        // No wait for an unmounted volume: the mount sweep (HEM-50) cleans its temp files.
        (volumes.providerFor(temp.volume) as? FsResult.Ok)?.value?.deleteTemp(temp)
    }

    private suspend fun provider(volume: VolumeId): FsResult<FileSystemProvider> {
        volumes.awaitVolume(volume)
        return volumes.providerFor(volume)
    }

    private companion object {
        const val CHUNK_SIZE = 256 * 1024
        const val CHECKPOINT_BYTES = 8L * 1024 * 1024
        const val NO_DESTINATION = "A copy needs a destination folder"
    }
}

/** A short text for a record's detail or a failed job's message; never a path (ADR 0008). */
internal fun describe(error: FsError): String =
    when (error) {
        is FsError.Io -> "I/O error"
        else -> error.toString()
    }
