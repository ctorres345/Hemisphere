package io.github.ctorres345.hemisphere.core.jobs.move

import io.github.ctorres345.hemisphere.core.fs.IoDispatcher
import io.github.ctorres345.hemisphere.core.fs.VolumeRepository
import io.github.ctorres345.hemisphere.core.jobs.JobContext
import io.github.ctorres345.hemisphere.core.jobs.JobCursor
import io.github.ctorres345.hemisphere.core.jobs.JobFailedException
import io.github.ctorres345.hemisphere.core.jobs.JobRecord
import io.github.ctorres345.hemisphere.core.jobs.JobRunner
import io.github.ctorres345.hemisphere.core.jobs.JobVolumes
import io.github.ctorres345.hemisphere.core.jobs.conflict.OldFiles
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyTuning
import io.github.ctorres345.hemisphere.core.jobs.copy.CountedCopy
import io.github.ctorres345.hemisphere.core.jobs.copy.awaitProvider
import io.github.ctorres345.hemisphere.core.jobs.orFail
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.JobRequest
import kotlinx.coroutines.CoroutineDispatcher
import javax.inject.Inject

/**
 * Moves the request's roots into its destination (architecture §4 "Fast paths", "Move across
 * volumes"). A root on the destination's volume goes in one provider `move` when the provider has
 * the `move` capability. Any other root is copied file by file through the copy's walk, and each
 * source file is deleted right after its copy landed and checked out ([SourceMoves]), so a stopped
 * move never leaves two full copies. A folder whose name another folder has is merged into it, entry
 * by entry. Then the emptied source folders are removed ([SourceFolders]).
 *
 * Each moved entry gets an Undo step (new path, old path); a source that could not be deleted is
 * recorded as kept, and the job still ends Done.
 */
internal class MoveJobRunner(
    private val volumes: VolumeRepository,
    private val oldFiles: OldFiles,
    ioDispatcher: CoroutineDispatcher,
    chunkSize: Int,
    checkpointBytes: Long,
) : JobRunner {
    private val copy = CountedCopy(volumes, oldFiles, ioDispatcher, chunkSize, checkpointBytes)

    @Inject
    constructor(
        volumes: VolumeRepository,
        oldFiles: OldFiles,
        @IoDispatcher ioDispatcher: CoroutineDispatcher,
    ) : this(volumes, oldFiles, ioDispatcher, CopyTuning.CHUNK_SIZE, CopyTuning.CHECKPOINT_BYTES)

    override suspend fun run(job: JobContext) {
        val destination = job.request.destination ?: throw JobFailedException(NO_DESTINATION)
        val target = volumes.awaitProvider(destination.volume).orFail()
        val steps = SourceMoves(target)
        val walk = copy.run(job, destination, target, steps)
        val folders =
            SourceFolders(target, JobVolumes(volumes, job.request), walk::record) { job.conflictOf(it)?.keptName }
        // HEM-48: a root moved whole left nothing behind; one that was copied or merged left its folders.
        for ((index, root) in job.request.roots.withIndex()) {
            val name = root.name.takeIf { walk.mayHaveEntered(index) }
            val source = (volumes.awaitProvider(root.volume) as? FsResult.Ok)?.value
            if (name != null && source != null) folders.clean(source, root, destination.child(name))
        }
        walk.end()
    }

    /** Settles the item a cancelled move stopped in, so it ends in one place ([CancelledMove]). */
    override suspend fun discard(
        request: JobRequest,
        cursor: JobCursor,
    ) {
        cancelled(request, cursor)
    }

    /** As [discard], with the records of a source the settling kept and of a Replace it stopped in. */
    override suspend fun cancelled(
        request: JobRequest,
        cursor: JobCursor,
    ): List<JobRecord> = CancelledMove(volumes).settle(request, cursor) + oldFiles.unfinished(cursor)

    private companion object {
        const val NO_DESTINATION = "A move needs a destination folder"
    }
}
