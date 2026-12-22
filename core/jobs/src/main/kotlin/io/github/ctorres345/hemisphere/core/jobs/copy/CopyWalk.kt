package io.github.ctorres345.hemisphere.core.jobs.copy

import io.github.ctorres345.hemisphere.core.fs.FileSystemProvider
import io.github.ctorres345.hemisphere.core.jobs.InternalEntries
import io.github.ctorres345.hemisphere.core.jobs.JobContext
import io.github.ctorres345.hemisphere.core.jobs.JobCursor
import io.github.ctorres345.hemisphere.core.jobs.JobFailedException
import io.github.ctorres345.hemisphere.core.jobs.JobRecord
import io.github.ctorres345.hemisphere.core.jobs.JobVolumes
import io.github.ctorres345.hemisphere.core.jobs.RecordType
import io.github.ctorres345.hemisphere.core.jobs.describe
import io.github.ctorres345.hemisphere.core.jobs.failure
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.encode
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/**
 * One run of a copy's walk (architecture §4 "What is stored"). Entries go in [WalkPosition] order;
 * on resume everything at or before the saved position is skipped, except the folders that lead
 * to it. Folders are created (an existing folder is merged into) and count as items for the
 * cursor; files go through [FileCopy]. An item that fails is recorded and the walk goes on; a
 * folder that fails skips what is inside it.
 *
 * The file the last run stopped in is continued only when the walk reaches that same position
 * ([JobCursor.currentItem]); otherwise its temp file is deleted.
 *
 * A move ([move]) walks the same way and adds its own steps: a root on the destination's volume goes
 * in one provider `move`, and every other file's source is deleted once it landed and checked out
 * (architecture §4 "Move across volumes").
 *
 * An entry the destination's limits refuse is recorded as failed without writing anything. A full
 * destination is no item's failure: it pauses the job, at the item it stopped in ([space]). Nor is a
 * card that was pulled: before a failure is recorded, [volumes] pauses the job with the cursor as saved.
 */
internal class CopyWalk(
    private val job: JobContext,
    private val target: FileSystemProvider,
    private val files: FileCopy,
    private val space: CopySpace,
    private val volumes: JobVolumes,
    private val move: MoveSteps? = null,
) : CopyProgress {
    private val resumeAfter = WalkPosition.decode(job.cursor.lastItem)

    /**
     * A move's file whose Undo step the last run saved before it could delete the source: its
     * position is both the cursor and the current item, with no temp file.
     */
    private val sourceDue =
        job.cursor.takeIf { move != null && it.tempPath == null && it.currentItem == it.lastItem }?.currentItem
    private var lastFinished = resumeAfter

    // A move saves each file's place before its rename, so it never needs this guess.
    override var mayHaveLanded = resumeAfter != null && move == null
        private set
    private var pending: JobCursor? = job.cursor.takeIf { it.currentItem != null || it.tempPath != null }
    override val savesBeforeRename = move != null

    /** Keeps the earlier run's temp fields until that file is continued or its temp file deleted. */
    override var cursor: JobCursor = job.cursor
        private set
    private var progress = job.savedProgress
    private var succeeded = 0
    private var firstError: FsError? = null

    suspend fun root(
        index: Int,
        root: FsPath,
        destination: FsPath,
        source: suspend () -> FsResult<FileSystemProvider>,
    ) {
        val position = WalkPosition(index, listOf(root.name.orEmpty()))
        if (position.finishedBy(resumeAfter)) return
        val name = root.name ?: return fail(position, root, FsError.InvalidName)
        when (val found = source()) {
            is FsResult.Err -> {
                fail(position, root, found.error)
            }

            is FsResult.Ok -> {
                val to = destination.child(name)
                if (move?.movesWhole(found.value, root, to) == true) {
                    moveRoot(found.value, root, to, position)
                } else {
                    when (val entry = found.value.stat(root)) {
                        is FsResult.Ok -> visit(found.value, root, entry.value, destination, position)
                        is FsResult.Err -> fail(position, root, entry.error, goneAfterMove = true)
                    }
                }
            }
        }
    }

    /**
     * Ends the run: Failed when this is the job's first run and every item tried failed. A resumed
     * run cannot tell what earlier runs copied, so it ends Done, with its failures recorded.
     */
    suspend fun end() {
        if (pending != null) {
            discardPending()
            job.checkpoint(cursor, progress)
        }
        val error = firstError
        if (succeeded == 0 && error != null && resumeAfter == null) {
            val verb = if (move == null) "copied" else "moved"
            throw JobFailedException("Nothing could be $verb: ${describe(error)}")
        }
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

    private suspend fun showTotalsOrPauseForSpace(item: FsPath) =
        space.whenCounted(progress) { totals ->
            progress = totals
            job.progress(totals, item)
        }

    override suspend fun checkpoint(cursor: JobCursor) {
        job.checkpoint(cursor, progress)
    }

    override fun nextTempCounter(): Long {
        cursor = cursor.copy(tempCounter = cursor.tempCounter + 1)
        return cursor.tempCounter
    }

    private suspend fun visit(
        provider: FileSystemProvider,
        source: FsPath,
        entry: Entry,
        destinationParent: FsPath,
        position: WalkPosition,
    ) {
        val after = resumeAfter
        val passedThrough = after != null && position <= after
        val refused = space.limits.check(entry.name, entry.size ?: 0)
        val recordedByEarlierRun = position == after
        when {
            passedThrough && entry.kind != Entry.Kind.Folder -> {
                if (sourceDue != null && position.encode() == sourceDue) {
                    moveFile(provider, source, destinationParent.child(entry.name), position, resumed = true)
                }
            }

            refused != null -> {
                if (recordedByEarlierRun) return
                discardPending()
                showTotalsOrPauseForSpace(source)
                fail(position, source, refused)
            }

            passedThrough -> {
                when (val folder = folder(destinationParent, entry.name)) {
                    is FsResult.Ok -> {
                        children(provider, source, folder.value, position)
                    }

                    is FsResult.Err -> {
                        volumes.pauseIfGone(folder.error)
                        progress = space.folderFailed(folder.error, progress, provider, source, position)
                        fail(position, source, folder.error)
                    }
                }
            }

            entry.kind == Entry.Kind.Folder -> {
                copyFolder(provider, source, entry, destinationParent, position)
            }

            else -> {
                copyFile(provider, source, entry, destinationParent, position)
            }
        }
    }

    private suspend fun copyFolder(
        provider: FileSystemProvider,
        source: FsPath,
        entry: Entry,
        destinationParent: FsPath,
        position: WalkPosition,
    ) {
        discardPending()
        when (val folder = folder(destinationParent, entry.name)) {
            is FsResult.Ok -> {
                succeeded++
                finished(position)
                children(provider, source, folder.value, position)
            }

            is FsResult.Err -> {
                volumes.pauseIfGone(folder.error)
                progress = space.folderFailed(folder.error, progress, provider, source, position)
                fail(position, source, folder.error)
            }
        }
    }

    private suspend fun copyFile(
        provider: FileSystemProvider,
        source: FsPath,
        entry: Entry,
        destinationParent: FsPath,
        position: WalkPosition,
    ) {
        val resume = pending?.takeIf { it.currentItem == position.encode() }
        discardPending(deleteTemp = resume == null)
        val startsFresh = resume == null
        if (startsFresh) showTotalsOrPauseForSpace(source)
        val outcome = files.copy(provider, source, entry, destinationParent, position, resume, this)
        val pausesHere = outcome == FsError.NoSpace
        if (!pausesHere) space.settled(position, entry.size ?: 0)
        when (outcome) {
            null -> {
                if (move == null) {
                    succeeded++
                    finished(position, itemDone = true)
                } else {
                    moveFile(provider, source, destinationParent.child(entry.name), position, resumed = false)
                }
            }

            FsError.NoSpace -> {
                fail(position, source, outcome)
            }

            else -> {
                progress = progress.copy(bytesTotal = progress.bytesTotal?.minus(entry.size ?: 0))
                fail(position, source, outcome)
            }
        }
    }

    /**
     * Reads a folder whole, hides the app's own entries, and visits the rest in walk order. A folder
     * that fails part way is recorded and not walked, so a later resume never skips entries this run
     * did not see.
     */
    private suspend fun children(
        provider: FileSystemProvider,
        source: FsPath,
        destination: FsPath,
        position: WalkPosition,
    ) {
        val entries = mutableListOf<Entry>()
        var error: FsError? = null
        provider.list(source).collect { batch ->
            when (batch) {
                is FsResult.Ok -> entries += batch.value
                is FsResult.Err -> error = batch.error
            }
        }
        error?.let {
            volumes.pauseIfGone(it)
            return record(listOf(failure(source, it)))
        }
        entries.removeAll { InternalEntries.isInternal(it.name) }
        entries.sortWith { a, b -> compareCodePoints(a.name, b.name) }
        for (child in entries) {
            val at = position.child(child.name)
            if (!at.finishedBy(
                    resumeAfter,
                )
            ) {
                visit(provider, source.child(child.name, child.ref), child, destination, at)
            }
        }
    }

    /** Creates [name] in [parent], or reuses a folder already there (folders merge, architecture §4). */
    private suspend fun folder(
        parent: FsPath,
        name: String,
    ): FsResult<FsPath> {
        val path = parent.child(name)
        return when (val made = target.createDirectory(path)) {
            is FsResult.Ok -> {
                FsResult.Ok(parent.child(made.value.name, made.value.ref))
            }

            is FsResult.Err -> {
                if (made.error != FsError.AlreadyExists) return made
                when (val there = target.stat(path)) {
                    is FsResult.Ok -> {
                        if (there.value.kind == Entry.Kind.Folder) {
                            FsResult.Ok(parent.child(there.value.name, there.value.ref))
                        } else {
                            FsResult.Err(FsError.AlreadyExists)
                        }
                    }

                    is FsResult.Err -> {
                        there
                    }
                }
            }
        }
    }

    private suspend fun finished(
        position: WalkPosition,
        itemDone: Boolean = false,
        records: List<JobRecord> = emptyList(),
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

    /**
     * Records [source] as failed. With [goneAfterMove], a root a move finished in an earlier run and
     * that is gone now ([FsError.NotFound]) is no failure: that move deleted it. A full destination
     * ([FsError.NoSpace]) pauses the job instead, with [source] still to do.
     */
    private suspend fun fail(
        position: WalkPosition,
        source: FsPath,
        error: FsError,
        goneAfterMove: Boolean = false,
    ) {
        volumes.pauseIfGone(error)
        val movedBefore = move != null && resumeAfter?.let { position <= it } == true
        if (goneAfterMove && movedBefore && error == FsError.NotFound) return
        if (error == FsError.NoSpace) {
            job.checkpoint(cursor, progress)
            pauseForSpace()
        }
        if (firstError == null) firstError = error
        finished(position, itemDone = true, records = listOf(failure(source, error)))
    }

    /**
     * Saves [records] that belong to no item of their own (a folder that could not be read, a source
     * folder a move removed or kept), with the cursor as it is.
     */
    suspend fun record(records: List<JobRecord>) {
        job.itemFinished(cursor, progress, records)
    }

    /**
     * Moves a whole root in one provider `move`, so no byte is copied. The position is saved as the
     * current item first, so a run that died after the move knows, on resume, that the root it finds
     * gone is at [to] because of it. A root at the saved position was moved by an earlier run.
     */
    private suspend fun moveRoot(
        provider: FileSystemProvider,
        root: FsPath,
        to: FsPath,
        position: WalkPosition,
    ) {
        val steps = move
        if (steps == null || resumeAfter?.let { position <= it } == true) return
        val marker = position.encode()
        val diedHere = job.cursor.currentItem == marker && job.cursor.tempPath == null
        discardPending()
        showTotalsOrPauseForSpace(root)
        cursor = cursor.copy(currentItem = marker)
        job.checkpoint(cursor, progress)
        // A cancel waits until the move and its Undo step are saved: a cancelled job is never resumed.
        withContext(NonCancellable) {
            val gone = diedHere && provider.stat(root) == FsResult.Err(FsError.NotFound)
            // The earlier run's move landed when the root is gone and [to] is there.
            val landedBefore = if (gone) (target.stat(to) as? FsResult.Ok)?.value else null
            val moved = landedBefore?.let { FsResult.Ok(it) } ?: steps.moveWhole(provider, root, to)
            cursor = cursor.copy(currentItem = null)
            val landed =
                when (moved) {
                    is FsResult.Ok -> to.parent().child(moved.value.name, moved.value.ref)
                    is FsResult.Err -> return@withContext fail(position, root, moved.error)
                }
            succeeded++
            val undo = JobRecord(RecordType.UndoStep, landed, root.encode())
            finished(position, itemDone = true, records = listOf(undo))
        }
    }

    /**
     * A move's file landed at [landed]. When a fresh `stat` of both checks out, the Undo step is saved
     * with the cursor and a mark that the source is due ([sourceDue]); then the source is deleted and
     * the mark cleared. A run that died in between finds the mark ([resumed]) and deletes the source
     * then. A failed check keeps the source: as a failed item, or after the Undo step as a kept source.
     */
    private suspend fun moveFile(
        provider: FileSystemProvider,
        source: FsPath,
        landed: FsPath,
        position: WalkPosition,
        resumed: Boolean,
    ) {
        val steps = move ?: return
        // A cancel waits until the source is deleted or kept: a cancelled job is never resumed, so a
        // cancel between the rename and the delete would leave the file complete in both places.
        withContext(NonCancellable) {
            val problem = steps.check(provider, source, landed, due = job.cursor.takeIf { resumed })
            if (problem != null) volumes.pauseIfGone(FsError.Io(problem))
            val records =
                when {
                    problem == null && !resumed -> {
                        succeeded++
                        // The source as it is now goes with the mark, so a later run deletes it only unchanged.
                        val now = (provider.stat(source) as? FsResult.Ok)?.value
                        cursor =
                            cursor.copy(
                                currentItem = position.encode(),
                                sourceSize = now?.size,
                                sourceModified = now?.modified?.toEpochMilli(),
                            )
                        val undo = JobRecord(RecordType.UndoStep, landed, source.encode())
                        finished(position, itemDone = true, records = listOf(undo))
                        listOfNotNull(steps.deleteSource(provider, source))
                    }

                    problem == null -> {
                        listOfNotNull(steps.deleteSource(provider, source))
                    }

                    resumed -> {
                        listOf(JobRecord(RecordType.SourceKept, source, problem))
                    }

                    else -> {
                        if (firstError == null) firstError = FsError.Io(problem)
                        val failure = JobRecord(RecordType.Failure, source, problem)
                        return@withContext finished(position, itemDone = true, records = listOf(failure))
                    }
                }
            val kept = records.firstOrNull()
            if (kept != null) volumes.pauseIfGone(FsError.Io(kept.detail))
            pending = null
            cursor = cursor.copy(currentItem = null, sourceSize = null, sourceModified = null)
            job.itemFinished(cursor, progress, records)
        }
    }

    /**
     * Drops the earlier run's unfinished file from the cursor, deleting its temp file unless that
     * file is being continued.
     */
    private suspend fun discardPending(deleteTemp: Boolean = true) {
        val stale = pending ?: return
        if (deleteTemp) {
            stale.tempPath?.let { target.deleteTemp(it) }
            progress = progress.copy(bytesDone = (progress.bytesDone - stale.bytesDone).coerceAtLeast(0))
        }
        pending = null
        cursor =
            cursor.copy(
                bytesDone = 0,
                tempPath = null,
                currentItem = null,
                sourceSize = null,
                sourceModified = null,
                renameDue = false,
            )
    }
}

/** What [FileCopy] reports to the walk while one file copies. */
internal interface CopyProgress {
    /** The cursor of the last finished item; [FileCopy] adds its own temp fields to checkpoints. */
    val cursor: JobCursor

    /**
     * Live byte progress: [delta] more bytes of [item], negative when an attempt is thrown away. Only a
     * positive [delta] may pause the job, so cleanup that takes bytes back always runs to its end.
     */
    suspend fun bytes(
        delta: Long,
        item: FsPath,
    )

    /** Saves [cursor] in the middle of a file. */
    suspend fun checkpoint(cursor: JobCursor)

    /** Takes the next temp counter; it is saved with the next checkpoint or finished item. */
    fun nextTempCounter(): Long

    /**
     * Whether a file's place is saved right before its rename into place (a move): a run that dies
     * after the rename then knows on resume that the file under the final name is its own.
     */
    val savesBeforeRename: Boolean

    /**
     * True until a resumed run finishes its first item: that item may have been renamed into place
     * by a run that died before saving so.
     */
    val mayHaveLanded: Boolean
}
