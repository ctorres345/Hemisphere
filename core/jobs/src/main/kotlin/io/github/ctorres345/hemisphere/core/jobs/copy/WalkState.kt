package io.github.ctorres345.hemisphere.core.jobs.copy

import io.github.ctorres345.hemisphere.core.fs.FileSystemProvider
import io.github.ctorres345.hemisphere.core.jobs.JobContext
import io.github.ctorres345.hemisphere.core.jobs.JobCursor
import io.github.ctorres345.hemisphere.core.jobs.JobFailedException
import io.github.ctorres345.hemisphere.core.jobs.JobRecord
import io.github.ctorres345.hemisphere.core.jobs.JobVolumes
import io.github.ctorres345.hemisphere.core.jobs.RecordType
import io.github.ctorres345.hemisphere.core.jobs.describe
import io.github.ctorres345.hemisphere.core.jobs.failure
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath

/** One entry the walk is at: its [name] at the source, and the destination folder it goes into. */
internal class WalkItem(
    val provider: FileSystemProvider,
    val source: FsPath,
    val name: String,
    val parent: FsPath,
    val position: WalkPosition,
)

/**
 * The place and progress of one run of a copy or move walk, and every way an item ends: finished,
 * failed or skipped, each saved with its records in one step (architecture §4 "What is stored").
 *
 * The file the last run stopped in is continued only when the walk reaches that same position
 * ([JobCursor.currentItem]); otherwise its temp file is deleted ([discardPending]).
 */
internal class WalkState(
    private val job: JobContext,
    private val target: FileSystemProvider,
    private val space: CopySpace,
    private val volumes: JobVolumes,
    private val moving: Boolean,
) : CopyProgress {
    /** Where the last run stopped; `null` for a job's first run. */
    val resumeAfter = WalkPosition.decode(job.cursor.lastItem)
    private var lastFinished = resumeAfter

    // A move saves each file's place before its rename, so it never needs this guess.
    override var mayHaveLanded = resumeAfter != null && !moving
        private set
    override val savesBeforeRename = moving
    private var pending: JobCursor? = job.cursor.takeIf { it.currentItem != null || it.tempPath != null }

    /** Keeps the earlier run's temp fields until that file is continued or its temp file deleted. */
    override var cursor: JobCursor = job.cursor
        private set

    /** The live progress; [LeftOut] takes the totals of what is not copied off it. */
    var progress = job.savedProgress
    private var succeeded = 0
    private var firstError: FsError? = null

    /** Whether the last run was past [position] already, or stopped right at it. */
    fun reachedBefore(position: WalkPosition): Boolean = resumeAfter?.let { position <= it } == true

    /** The unfinished file of the last run, when it is the one at [position]. */
    fun pendingAt(position: WalkPosition): JobCursor? = pending?.takeIf { it.currentItem == position.encode() }

    /**
     * Drops the earlier run's unfinished file from the cursor, deleting its temp file unless that
     * file is being continued.
     */
    suspend fun discardPending(deleteTemp: Boolean = true) {
        val stale = pending ?: return
        if (deleteTemp) dropTemp(stale)
        pending = null
        cursor = cursor.betweenItems()
    }

    /** Deletes the temp file of [unfinished] and takes its bytes off the progress. */
    suspend fun dropTemp(unfinished: JobCursor) {
        unfinished.tempPath?.let { target.deleteTemp(it) }
        progress = progress.copy(bytesDone = (progress.bytesDone - unfinished.bytesDone).coerceAtLeast(0))
    }

    override suspend fun bytes(
        delta: Long,
        item: FsPath,
    ) {
        progress = progress.copy(bytesDone = (progress.bytesDone + delta).coerceAtLeast(0))
        job.progress(progress, item)
        space.wrote(delta)
        if (delta > 0) showTotalsOrPauseForSpace(item)
    }

    suspend fun showTotalsOrPauseForSpace(item: FsPath) =
        space.whenCounted(progress) { totals ->
            progress = totals
            job.progress(totals, item)
        }

    override suspend fun checkpoint(
        cursor: JobCursor,
        records: List<JobRecord>,
    ) {
        job.checkpoint(cursor, progress, records)
    }

    /** Saves the place before a question, which a pulled card must not cause: its names look taken or gone. */
    suspend fun readyToAsk() {
        pauseIfGone()
        checkpoint()
    }

    /** Saves the place between items. */
    suspend fun checkpoint() = checkpoint(cursor)

    /** Saves [change] of the cursor in the middle of an item with no temp file (a move's own steps). */
    suspend fun mark(
        records: List<JobRecord> = emptyList(),
        change: (JobCursor) -> JobCursor,
    ) {
        cursor = change(cursor)
        checkpoint(cursor, records)
    }

    /** Takes the item's own marks off the cursor; the save of how it ended drops them from the job. */
    fun clearItem() {
        cursor = cursor.betweenItems()
    }

    override fun nextTempCounter(): Long {
        cursor = cursor.copy(tempCounter = cursor.tempCounter + 1)
        return cursor.tempCounter
    }

    /**
     * The item at [position] is in the destination: a folder that was made, or with [itemDone] a file.
     * [mark] adds the item's last step still to do to the cursor, a move's source that is due;
     * [clearMark] ends it.
     */
    suspend fun landed(
        position: WalkPosition,
        itemDone: Boolean = false,
        records: List<JobRecord> = emptyList(),
        mark: (JobCursor) -> JobCursor = { it },
    ) {
        cursor = mark(cursor)
        succeeded++
        finished(position, itemDone, records)
    }

    /** Pauses the job when a card was pulled ([JobVolumes.pauseIfGone]). Call it before anything is given up. */
    suspend fun pauseIfGone(error: FsError? = null) = volumes.pauseIfGone(error)

    /**
     * Records [source] as failed, with [detail] or the error's own text. A full destination
     * ([FsError.NoSpace]) pauses the job instead, with [source] still to do.
     */
    suspend fun fail(
        position: WalkPosition,
        source: FsPath,
        error: FsError,
        detail: String? = null,
    ) {
        pauseIfGone(error)
        if (error == FsError.NoSpace) {
            checkpoint()
            pauseForSpace()
        }
        if (firstError == null) firstError = error
        val record = detail?.let { JobRecord(RecordType.Failure, source, it) } ?: failure(source, error)
        finished(position, itemDone = true, records = listOf(record))
    }

    /** Records [item] as left out by a conflict answer. */
    suspend fun skip(item: WalkItem) =
        finished(item.position, itemDone = true, records = listOf(JobRecord(RecordType.Skip, item.source)))

    /** Ends the last step a finished item still had: a move's source that was due. */
    suspend fun clearMark(records: List<JobRecord>) {
        pending = null
        cursor = cursor.betweenItems()
        job.itemFinished(cursor, progress, records)
    }

    /**
     * Ends the run: Failed when this is the job's first run and every item tried failed. A resumed
     * run cannot tell what earlier runs copied, so it ends Done, with its failures recorded.
     */
    suspend fun end() {
        if (pending != null) {
            discardPending()
            checkpoint()
        }
        val error = firstError
        if (succeeded == 0 && error != null && resumeAfter == null) {
            val verb = if (moving) "moved" else "copied"
            throw JobFailedException("Nothing could be $verb: ${describe(error)}")
        }
    }

    private suspend fun finished(
        position: WalkPosition,
        itemDone: Boolean,
        records: List<JobRecord>,
    ) {
        mayHaveLanded = false
        val last = lastFinished
        if (last == null || position > last) {
            lastFinished = position
            cursor = cursor.copy(lastItem = position.encode())
        }
        if (itemDone) {
            space.settled(position)
            progress = progress.copy(itemsDone = progress.itemsDone + 1)
        }
        job.itemFinished(cursor, progress, records)
    }
}
