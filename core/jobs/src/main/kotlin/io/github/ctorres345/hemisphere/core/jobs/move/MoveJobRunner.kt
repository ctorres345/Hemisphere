package io.github.ctorres345.hemisphere.core.jobs.move

import io.github.ctorres345.hemisphere.core.fs.IoDispatcher
import io.github.ctorres345.hemisphere.core.fs.VolumeRepository
import io.github.ctorres345.hemisphere.core.jobs.JobContext
import io.github.ctorres345.hemisphere.core.jobs.JobCursor
import io.github.ctorres345.hemisphere.core.jobs.JobFailedException
import io.github.ctorres345.hemisphere.core.jobs.JobRecord
import io.github.ctorres345.hemisphere.core.jobs.JobRunner
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyTuning
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyWalk
import io.github.ctorres345.hemisphere.core.jobs.copy.FileCopy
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
 * move never leaves two full copies. Then the emptied source folders are removed ([SourceFolders]).
 *
 * Each moved entry gets an Undo step (new path, old path); a source that could not be deleted is
 * recorded as kept, and the job still ends Done.
 */
internal class MoveJobRunner(
    private val volumes: VolumeRepository,
    private val ioDispatcher: CoroutineDispatcher,
    private val chunkSize: Int,
    private val checkpointBytes: Long,
) : JobRunner {
    @Inject
    constructor(
        volumes: VolumeRepository,
        @IoDispatcher ioDispatcher: CoroutineDispatcher,
    ) : this(volumes, ioDispatcher, CopyTuning.CHUNK_SIZE, CopyTuning.CHECKPOINT_BYTES)

    override suspend fun run(job: JobContext) {
        val destination = job.request.destination ?: throw JobFailedException(NO_DESTINATION)
        val target = volumes.awaitProvider(destination.volume).orFail()
        val files = FileCopy(job.id, target, ioDispatcher, chunkSize, checkpointBytes)
        val steps = SourceMoves(target)
        val walk = CopyWalk(job, target, files, steps)
        job.request.roots.forEachIndexed { index, root ->
            walk.root(index, root, destination) { volumes.awaitProvider(root.volume) }
        }
        // Only roots the walk copied left folders behind; a whole move left none.
        val folders = SourceFolders(target, walk::record)
        for (root in job.request.roots) {
            val name = root.name
            val source = (volumes.awaitProvider(root.volume) as? FsResult.Ok)?.value
            if (name != null && source != null && !steps.movesWhole(source, root, destination.child(name))) {
                folders.clean(source, root, destination.child(name))
            }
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

    /** As [discard], with the records of a source the settling kept. */
    override suspend fun cancelled(
        request: JobRequest,
        cursor: JobCursor,
    ): List<JobRecord> = CancelledMove(volumes).settle(request, cursor)

    private companion object {
        const val NO_DESTINATION = "A move needs a destination folder"
    }
}
