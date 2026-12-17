package io.github.ctorres345.hemisphere.core.jobs.copy

import io.github.ctorres345.hemisphere.core.fs.FileSystemProvider
import io.github.ctorres345.hemisphere.core.jobs.InternalEntries
import io.github.ctorres345.hemisphere.core.jobs.JobContext
import io.github.ctorres345.hemisphere.core.jobs.JobCursor
import io.github.ctorres345.hemisphere.core.jobs.JobFailedException
import io.github.ctorres345.hemisphere.core.jobs.JobRecord
import io.github.ctorres345.hemisphere.core.jobs.RecordType
import io.github.ctorres345.hemisphere.core.jobs.describe
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult

/**
 * One run of a copy's walk (architecture §4 "What is stored"). Entries go in [WalkPosition] order;
 * on resume everything at or before the saved position is skipped, except the folders that lead
 * to it. Folders are created (an existing folder is merged into) and count as items for the
 * cursor; files go through [FileCopy]. An item that fails is recorded and the walk goes on; a
 * folder that fails skips what is inside it.
 *
 * The file the last run stopped in is continued only when the walk reaches that same position
 * ([JobCursor.currentItem]); otherwise its temp file is deleted.
 */
internal class CopyWalk(
    private val job: JobContext,
    private val target: FileSystemProvider,
    private val files: FileCopy,
) : CopyProgress {
    private val resumeAfter = WalkPosition.decode(job.cursor.lastItem)
    private var lastFinished = resumeAfter
    override var mayHaveLanded = resumeAfter != null
        private set
    private var pending: JobCursor? = job.cursor.takeIf { it.currentItem != null || it.tempPath != null }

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
        if (skipped(position)) return
        if (root.name == null) return fail(position, root, FsError.InvalidName)
        when (val found = source()) {
            is FsResult.Err -> fail(position, root, found.error)
            is FsResult.Ok -> visitRoot(found.value, root, destination, position)
        }
    }

    private suspend fun visitRoot(
        provider: FileSystemProvider,
        root: FsPath,
        destination: FsPath,
        position: WalkPosition,
    ) {
        when (val entry = provider.stat(root)) {
            is FsResult.Ok -> visit(provider, root, entry.value, destination, position)
            is FsResult.Err -> fail(position, root, entry.error)
        }
    }

    /**
     * Ends the run: Failed when this is the job's first run and every item tried failed. A resumed
     * run cannot tell what earlier runs copied, so it ends Done, with its failures recorded.
     */
    suspend fun end() {
        discardPending()
        val error = firstError
        if (succeeded == 0 && error != null && resumeAfter == null) {
            throw JobFailedException("Nothing could be copied: ${describe(error)}")
        }
    }

    override suspend fun bytes(
        delta: Long,
        item: FsPath,
    ) {
        progress = progress.copy(bytesDone = (progress.bytesDone + delta).coerceAtLeast(0))
        job.progress(progress, item)
    }

    override suspend fun checkpoint(cursor: JobCursor) {
        job.checkpoint(cursor, progress)
    }

    override fun nextTempCounter(): Long {
        cursor = cursor.copy(tempCounter = cursor.tempCounter + 1)
        return cursor.tempCounter
    }

    /**
     * Whether [position] and everything inside it were finished by an earlier run: it comes before
     * the saved position and does not lead to it. The saved position itself may be a folder whose
     * contents come after it, so [visit] decides that one.
     */
    private fun skipped(position: WalkPosition): Boolean {
        val after = resumeAfter ?: return false
        return position < after && !position.holds(after)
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
        when {
            passedThrough && entry.kind == Entry.Kind.Folder -> {
                when (val folder = folder(destinationParent, entry.name)) {
                    is FsResult.Ok -> children(provider, source, folder.value, position)
                    is FsResult.Err -> fail(position, source, folder.error)
                }
            }

            passedThrough -> {}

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
        when (val outcome = files.copy(provider, source, entry, destinationParent, position, resume, this)) {
            null -> {
                succeeded++
                finished(position, itemDone = true)
            }

            else -> {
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
        error?.let { return record(source, it) }
        entries.removeAll { InternalEntries.isInternal(it.name) }
        entries.sortWith { a, b -> compareCodePoints(a.name, b.name) }
        for (child in entries) {
            val at = position.child(child.name)
            if (!skipped(at)) visit(provider, source.child(child.name, child.ref), child, destination, at)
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
        if (itemDone) progress = progress.copy(itemsDone = progress.itemsDone + 1)
        job.itemFinished(cursor, progress, records)
    }

    private suspend fun fail(
        position: WalkPosition,
        source: FsPath,
        error: FsError,
    ) {
        if (firstError == null) firstError = error
        finished(position, itemDone = true, records = listOf(failure(source, error)))
    }

    /** A failure with no item of its own (a folder that could not be read): records only. */
    private suspend fun record(
        source: FsPath,
        error: FsError,
    ) {
        job.itemFinished(cursor, progress, listOf(failure(source, error)))
    }

    /**
     * Drops the earlier run's unfinished file from the cursor, deleting its temp file unless that
     * file is being continued.
     */
    private suspend fun discardPending(deleteTemp: Boolean = true) {
        val stale = pending ?: return
        if (deleteTemp) stale.tempPath?.let { target.deleteTemp(it) }
        pending = null
        cursor =
            cursor.copy(bytesDone = 0, tempPath = null, currentItem = null, sourceSize = null, sourceModified = null)
    }

    private fun failure(
        source: FsPath,
        error: FsError,
    ) = JobRecord(RecordType.Failure, source, describe(error))
}

/** What [FileCopy] reports to the walk while one file copies. */
internal interface CopyProgress {
    /** The cursor of the last finished item; [FileCopy] adds its own temp fields to checkpoints. */
    val cursor: JobCursor

    /** Live byte progress: [delta] more bytes of [item] (negative when an attempt is thrown away). */
    suspend fun bytes(
        delta: Long,
        item: FsPath,
    )

    /** Saves [cursor] in the middle of a file. */
    suspend fun checkpoint(cursor: JobCursor)

    /** Takes the next temp counter; it is saved with the next checkpoint or finished item. */
    fun nextTempCounter(): Long

    /**
     * True until a resumed run finishes its first item: that item may have been renamed into place
     * by a run that died before saving so.
     */
    val mayHaveLanded: Boolean
}
