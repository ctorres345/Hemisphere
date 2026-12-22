package io.github.ctorres345.hemisphere.core.jobs.undo

import io.github.ctorres345.hemisphere.core.fs.IoDispatcher
import io.github.ctorres345.hemisphere.core.fs.VolumeRepository
import io.github.ctorres345.hemisphere.core.jobs.JobContext
import io.github.ctorres345.hemisphere.core.jobs.JobCursor
import io.github.ctorres345.hemisphere.core.jobs.JobFailedException
import io.github.ctorres345.hemisphere.core.jobs.JobRunner
import io.github.ctorres345.hemisphere.core.jobs.JobVolumes
import io.github.ctorres345.hemisphere.core.jobs.RecordType
import io.github.ctorres345.hemisphere.core.jobs.VolumeLocks
import io.github.ctorres345.hemisphere.core.jobs.conflict.OldFiles
import io.github.ctorres345.hemisphere.core.jobs.copy.CopySizes
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyTuning
import io.github.ctorres345.hemisphere.core.jobs.copy.discardTempIfMounted
import io.github.ctorres345.hemisphere.core.jobs.db.StateDatabase
import io.github.ctorres345.hemisphere.core.jobs.move.dropStoppedCopy
import io.github.ctorres345.hemisphere.core.jobs.trash.TrashSupport
import io.github.ctorres345.hemisphere.core.jobs.volumes
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.JobRequest
import kotlinx.coroutines.CoroutineDispatcher
import javax.inject.Inject

/**
 * Reverses a finished delete, move or copy with Replace, from what the `undo` table kept of it (architecture §5
 * "Undo"), its last change first. Before it touches anything it looks at every entry: when one was changed,
 * moved again, or its old name was taken, the job fails and nothing is undone. A change that comes later
 * leaves that one entry as it is, and the job ends Failed with the rest undone. Nothing is ever overwritten
 * and nothing is deleted for good but empty folders and the source of a checked copy.
 *
 * Each step is saved before it starts, so a run that died in it can tell its own work from someone else's.
 */
internal class UndoJobRunner(
    private val volumes: VolumeRepository,
    private val trash: UndoTrash,
    private val oldFiles: OldFiles,
    private val database: StateDatabase,
    private val ioDispatcher: CoroutineDispatcher,
    private val sizes: CopySizes,
) : JobRunner {
    @Inject
    constructor(
        volumes: VolumeRepository,
        locks: VolumeLocks,
        support: TrashSupport,
        oldFiles: OldFiles,
        database: StateDatabase,
        @IoDispatcher ioDispatcher: CoroutineDispatcher,
    ) : this(
        volumes,
        UndoTrash(locks, support, database.trash()),
        oldFiles,
        database,
        ioDispatcher,
        CopySizes(CopyTuning.CHUNK_SIZE, CopyTuning.CHECKPOINT_BYTES),
    )

    override suspend fun run(job: JobContext) {
        val steps = stepsOf(job.request) ?: throw JobFailedException(NOTHING_SAVED)
        val count = steps.count()
        if (count == 0) throw JobFailedException(NOTHING_SAVED)
        job.request.volumes.forEach { volumes.awaitVolume(it) }
        val jobVolumes = JobVolumes(volumes, job.request)
        val files = FileReturn(job, volumes, FileReturn.Copying(oldFiles, jobVolumes, ioDispatcher, sizes))
        val undo = UndoRun(job, volumes, jobVolumes, trash, files, count)
        if (job.cursor == JobCursor()) {
            for (index in 0 until count) undo.checkBefore(steps.at(index))
        }
        for (index in undo.start until count) undo.perform(index, steps.at(index))
        val failures = database.jobs().records(job.id.value).filter { it.type == RecordType.Failure.name }
        if (failures.isNotEmpty()) throw JobFailedException("Not everything could be undone. ${failures[0].detail}")
    }

    /** Settles the step a cancelled undo stopped in, so its entry ends in one place. */
    override suspend fun discard(
        request: JobRequest,
        cursor: JobCursor,
    ) {
        val step = cursor.lastItem?.toIntOrNull()?.let { stepsOf(request)?.at(it) }
        val claim = cursor.replacing
        if (step is UndoStep.PutBack && cursor.tempPath != null) {
            val source = (volumes.providerFor(step.from.volume) as? FsResult.Ok)?.value
            val target = (volumes.providerFor(step.to.volume) as? FsResult.Ok)?.value
            if (source != null && target != null) {
                volumes.dropStoppedCopy(source to step.from, target to step.to, cursor)
            } else {
                volumes.discardTempIfMounted(cursor)
            }
        }
        if (claim != null) step?.place?.let { trash.settle(it, claim) }
    }

    private fun stepsOf(request: JobRequest): UndoSteps? {
        val undoId = request.undoId
        return if (undoId == null) null else UndoSteps(database.undo(), undoId)
    }

    private companion object {
        const val NOTHING_SAVED = "What this job would undo is not known any more"
    }
}
