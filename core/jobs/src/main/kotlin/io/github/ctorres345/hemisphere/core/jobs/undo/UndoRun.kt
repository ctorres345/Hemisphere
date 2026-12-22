package io.github.ctorres345.hemisphere.core.jobs.undo

import io.github.ctorres345.hemisphere.core.fs.FileSystemProvider
import io.github.ctorres345.hemisphere.core.fs.VolumeRepository
import io.github.ctorres345.hemisphere.core.jobs.JobContext
import io.github.ctorres345.hemisphere.core.jobs.JobCursor
import io.github.ctorres345.hemisphere.core.jobs.JobFailedException
import io.github.ctorres345.hemisphere.core.jobs.JobRecord
import io.github.ctorres345.hemisphere.core.jobs.JobVolumes
import io.github.ctorres345.hemisphere.core.jobs.RecordType
import io.github.ctorres345.hemisphere.core.jobs.conflict.surelyGone
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyProgress
import io.github.ctorres345.hemisphere.core.jobs.copy.WalkPosition
import io.github.ctorres345.hemisphere.core.jobs.move.SourceMoves
import io.github.ctorres345.hemisphere.core.jobs.move.dropStoppedCopy
import io.github.ctorres345.hemisphere.core.jobs.pauseForVolume
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/**
 * One run of an undo over its [count] steps. The cursor's `lastItem` is how many steps are done, and its
 * `currentItem` marks the step a run is in.
 */
internal class UndoRun(
    private val job: JobContext,
    private val volumes: VolumeRepository,
    private val jobVolumes: JobVolumes,
    private val trash: UndoTrash,
    private val files: FileReturn,
    count: Int,
) : CopyProgress {
    /** The first step that is not done yet. */
    val start: Int = job.cursor.lastItem?.toIntOrNull() ?: 0
    private var progress = job.savedProgress.copy(itemsTotal = count.toLong())

    override var cursor: JobCursor = JobCursor(lastItem = start.toString(), tempCounter = job.cursor.tempCounter)
        private set
    override val savesBeforeRename = true
    override val mayHaveLanded = false

    /** Names a checked step brings a file from Trash back to. What they hold now is not what later steps find. */
    private val refilled = mutableSetOf<FsPath>()

    /**
     * Fails the job when [step] cannot be undone as things are now; nothing was touched yet. The steps come in
     * order, as a job can put two files at one name, the second replacing the first.
     */
    suspend fun checkBefore(step: UndoStep) {
        val problem =
            when (step) {
                is UndoStep.PutBack -> {
                    if (step.from in refilled) problemTaking(step) else problemWith(step)
                }

                is UndoStep.SetAside -> {
                    if (step.path in refilled) null else provider(step.path).problemAt(step.path, step.left)
                }

                is UndoStep.Restore -> {
                    trash.problemWith(step).also { if (step.isNameFreed) refilled += step.path }
                }

                is UndoStep.RemakeFolder -> {
                    provider(step.path).problemHoldingFolder(step.path)
                }

                is UndoStep.RemoveFolder, UndoStep.None -> {
                    null
                }
            }
        if (problem != null) {
            jobVolumes.pauseIfGone(problem.error)
            throw JobFailedException(problem.text)
        }
    }

    /** Undoes [step], number [index], and saves how that went. */
    suspend fun perform(
        index: Int,
        step: UndoStep,
    ) {
        val stopped = job.cursor.takeIf { index == start && it.currentItem != null }
        val at = WalkPosition(index, listOf(step.name))
        job.progress(progress, null)
        if (stopped == null) checkpoint(cursor.copy(currentItem = at.encode()))
        val problem = undo(step, at, stopped)
        if (problem != null) jobVolumes.pauseIfGone(problem.error)
        cursor = cursor.copy(lastItem = (index + 1).toString())
        progress = progress.copy(itemsDone = progress.itemsDone + 1)
        val failure = problem?.let { JobRecord(RecordType.Failure, step.place ?: job.request.roots.first(), it.text) }
        job.itemFinished(cursor, progress, listOfNotNull(failure))
    }

    private suspend fun undo(
        step: UndoStep,
        at: WalkPosition,
        stopped: JobCursor?,
    ): UndoProblem? =
        when (step) {
            is UndoStep.PutBack -> {
                putBack(step, at, stopped)
            }

            is UndoStep.SetAside -> {
                setAside(step.path, at, stopped) { provider(step.path).problemAt(step.path, step.left) }
            }

            is UndoStep.Restore -> {
                withContext(NonCancellable) { trash.restore(step, isResumed = stopped != null) }
            }

            is UndoStep.RemoveFolder -> {
                provider(step.path).deleteEmptyFolder(step.path).problem()?.takeUnless { it.error in KEPT_OR_GONE }
            }

            is UndoStep.RemakeFolder -> {
                provider(step.path).problemMaking(step.path)
            }

            UndoStep.None -> {
                null
            }
        }

    private suspend fun putBack(
        step: UndoStep.PutBack,
        at: WalkPosition,
        stopped: JobCursor?,
    ): UndoProblem? {
        val source = provider(step.from)
        val target = provider(step.to)
        val isMidCopy = stopped != null && stopped.tempPath != null
        // Without its time: SAF cannot set it, and FAT rounds it.
        val returned = step.left?.copy(modified = null)
        val isBack = stopped != null && source.surelyGone(step.from) && target.problemAt(step.to, returned) == null
        val hasOriginal = step.isMaybeCopy && !isMidCopy && target.stat(step.to) is FsResult.Ok
        return when {
            stopped?.replacing != null || (hasOriginal && !isBack) -> {
                dropCopy(step, at, stopped)
            }

            isBack -> {
                null
            }

            isMidCopy -> {
                goOnCopying(step, at, stopped)
            }

            else -> {
                problemWith(step) ?: target.problemMaking(step.to.parent()) ?: move(step, at, stopped)
            }
        }
    }

    /** Goes on with a [stopped] copy, which may have the old name already. One that cannot go on is dropped. */
    private suspend fun goOnCopying(
        step: UndoStep.PutBack,
        at: WalkPosition,
        stopped: JobCursor,
    ): UndoProblem? {
        val source = provider(step.from)
        val target = provider(step.to)
        val problem = source.problemAt(step.from, step.left) ?: target.problemMaking(step.to.parent())
        if (problem == null) return move(step, at, stopped)
        jobVolumes.pauseIfGone(problem.error)
        volumes.dropStoppedCopy(source to step.from, target to step.to, stopped)
        return problem
    }

    /** Sends the copy to Trash: its original was never removed, and must still be there. */
    private suspend fun dropCopy(
        step: UndoStep.PutBack,
        at: WalkPosition,
        stopped: JobCursor?,
    ): UndoProblem? {
        val problem =
            setAside(step.from, at, stopped) {
                provider(step.from).problemAt(step.from, step.left) ?: provider(step.to).problemAt(step.to, left = null)
            }
        val isExplained = problem == null || problem.text == UndoProblem.CHANGED
        return if (isExplained) problem else UndoProblem(UndoProblem.COPY_KEPT, problem?.error)
    }

    private suspend fun move(
        step: UndoStep.PutBack,
        at: WalkPosition,
        stopped: JobCursor?,
    ): UndoProblem? {
        val source = provider(step.from)
        val target = provider(step.to)
        val moves = SourceMoves(target)
        return if (moves.movesWhole(source, step.from, step.to)) {
            withContext(NonCancellable) { moves.moveWhole(source, step.from, step.to).problem() }
        } else {
            files.copyBack(source to step.from, target to step.to, at, stopped?.takeIf { it.tempPath != null }, this)
        }
    }

    /**
     * Sends [path] to Trash unless [check] finds a problem. A [stopped] run saved its claim before it moved
     * anything, so the entry may still be here, and may have been changed since.
     */
    private suspend fun setAside(
        path: FsPath,
        at: WalkPosition,
        stopped: JobCursor?,
        check: suspend () -> UndoProblem?,
    ): UndoProblem? =
        withContext(NonCancellable) {
            val settled = stopped?.replacing?.let { trash.settle(path, it) }
            if (settled != null) {
                settled.problem()
            } else {
                check() ?: trash.setAside(path) { id ->
                    checkpoint(cursor.copy(currentItem = at.encode(), target = path, replacing = id))
                }
            }
        }

    private suspend fun problemWith(step: UndoStep.PutBack): UndoProblem? =
        provider(step.from).problemAt(step.from, step.left)
            ?: problemTaking(step)

    private suspend fun problemTaking(step: UndoStep.PutBack): UndoProblem? =
        if (step.isMaybeCopy) null else provider(step.to).problemTaking(step.to)

    /** The provider of [path]'s volume; pauses the job when the volume is out. */
    private suspend fun provider(path: FsPath): FileSystemProvider =
        when (val found = volumes.providerFor(path.volume)) {
            is FsResult.Ok -> {
                found.value
            }

            is FsResult.Err -> {
                jobVolumes.pauseIfGone(found.error)
                if (found.error == FsError.VolumeUnavailable) pauseForVolume()
                throw JobFailedException(UndoProblem(found.error).text)
            }
        }

    override suspend fun bytes(
        delta: Long,
        item: FsPath,
    ) {
        progress = progress.copy(bytesDone = (progress.bytesDone + delta).coerceAtLeast(0))
        job.progress(progress, item)
    }

    override suspend fun checkpoint(
        cursor: JobCursor,
        records: List<JobRecord>,
    ) = job.checkpoint(cursor, progress, records)

    override fun nextTempCounter(): Long {
        cursor = cursor.copy(tempCounter = cursor.tempCounter + 1)
        return cursor.tempCounter
    }
}

private val UndoStep.name: String get() = place?.name.orEmpty()

/** SAF has no call that removes only an empty folder, so there it stays, as a move's emptied source folders do. */
private val KEPT_OR_GONE = setOf(FsError.Unsupported, FsError.NotFound)
