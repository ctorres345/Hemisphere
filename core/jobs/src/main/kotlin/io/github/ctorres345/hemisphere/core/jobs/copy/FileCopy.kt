package io.github.ctorres345.hemisphere.core.jobs.copy

import io.github.ctorres345.hemisphere.core.fs.Sink
import io.github.ctorres345.hemisphere.core.fs.WriteMode
import io.github.ctorres345.hemisphere.core.fs.fsErrorOf
import io.github.ctorres345.hemisphere.core.jobs.InternalEntries
import io.github.ctorres345.hemisphere.core.jobs.JobContext
import io.github.ctorres345.hemisphere.core.jobs.JobCursor
import io.github.ctorres345.hemisphere.core.jobs.JobPausedException
import io.github.ctorres345.hemisphere.core.jobs.JobRecord
import io.github.ctorres345.hemisphere.core.jobs.conflict.Placement
import io.github.ctorres345.hemisphere.core.jobs.describe
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * Copies one file (architecture §4 "Copy", "Temp files", "Pause", "Modified times"): stream it in
 * chunks into `.hemisphere-part-<job>-<n>`, close the sink (which syncs), check the temp file has
 * exactly the source's bytes and the source did not change, then rename the temp file into place
 * and give it the source's modified time. A failed check restarts the file once, then fails it.
 * Any failure deletes the temp file, so nothing half-written ever has the final name. When a conflict
 * answer replaces a file, that one is removed ([FilePlacing]) only once the temp file passed its check.
 *
 * A stop (pause or cancel, or the job's own pause when [space] runs out) lands at a chunk boundary:
 * the sink is closed and the temp file's length saved in the cursor, so a resume can continue it
 * and a cancel can delete it. A card pulled in the middle of a file pauses the job the same way
 * ([FilePlacing.volumes]), and its temp file is continued only with [JobContext.mayAppend].
 */
internal class FileCopy(
    private val job: JobContext,
    val placing: FilePlacing,
    private val space: CopySpace,
    private val ioDispatcher: CoroutineDispatcher,
    private val sizes: CopySizes,
) {
    private val target = placing.target
    private val buffer = ByteArray(sizes.chunk)

    /** Copies [walked], which is [entry] at the source, to [place]; [resume] is its unfinished earlier run. */
    suspend fun copy(
        walked: WalkItem,
        entry: Entry,
        place: Placement.Write,
        resume: JobCursor?,
        progress: CopyProgress,
    ): CopyOutcome {
        val item = CopyItem(walked, place, resume, progress)
        var result: CopyAttempt = attempt(item, entry, resume)
        if (result == CopyAttempt.Restart) {
            val now = (item.provider.stat(item.source) as? FsResult.Ok)?.value
            result = now?.let { attempt(item, it, resume = null) } ?: CopyOutcome.Failed(FsError.NotFound)
        }
        return when (result) {
            CopyAttempt.Restart -> CopyOutcome.Failed(FsError.Io("the source changed or a write was short twice"))
            CopyOutcome.Failed(FsError.NoSpace) -> outOfSpace(item, entry)
            is CopyOutcome -> result
        }
    }

    private suspend fun outOfSpace(
        item: CopyItem,
        source: Entry,
    ): CopyOutcome =
        when {
            placing.landedUnsaved(item, source) -> CopyOutcome.Landed
            placing.nameIsTaken(item) -> CopyOutcome.NameTaken(written = null)
            else -> CopyOutcome.Failed(FsError.NoSpace)
        }

    /**
     * One try at the file, from [source] as it is now. With [resume] it continues the earlier run's
     * temp file when it can, and counts the file as done when that run renamed it in place but died
     * before saving so (no temp file, and the final file has the source's size).
     */
    private suspend fun attempt(
        item: CopyItem,
        source: Entry,
        resume: JobCursor?,
    ): CopyAttempt {
        val temp = resume?.tempPath ?: return fresh(item, source)
        val same = unchanged(resume, source)
        val stat = target.stat(temp)
        // On an id-addressed volume a temp path renamed into place resolves to the final file.
        val tempEntry = (stat as? FsResult.Ok)?.value?.takeIf { it.name.startsWith(InternalEntries.COPY_TEMP_PREFIX) }
        return when {
            stat is FsResult.Err && stat.error != FsError.NotFound -> {
                target.deleteTemp(temp)
                item.takeBack(resume.bytesDone)
                CopyOutcome.Failed(stat.error)
            }

            tempEntry == null -> {
                noTemp(item, source, resume, same)
            }

            same && canAppend(item, tempEntry, resume, source) -> {
                append(item, source, TempFile(temp, tempEntry.size ?: 0, resume.tempCounter, resume.bytesDone))
            }

            else -> {
                target.deleteTemp(temp)
                item.takeBack(resume.bytesDone)
                fresh(item, source)
            }
        }
    }

    /**
     * The earlier run's temp file is gone. When that run renamed it into place, the file counts as
     * done if the source is unchanged; its own copy of a source that changed since is deleted
     * and the file started over, so it never blocks its own name.
     */
    private suspend fun noTemp(
        item: CopyItem,
        source: Entry,
        resume: JobCursor,
        same: Boolean,
    ): CopyAttempt {
        val due = renameWasDue(item, resume)
        if (same && due && placing.landed(item, source)) return CopyOutcome.Landed
        if (due && item.savesBeforeRename) {
            val stale = placing.finalEntry(item)
            if (stale?.kind == Entry.Kind.File && stale.size == resume.sourceSize) target.delete(item.final)
        }
        item.takeBack(resume.bytesDone)
        return fresh(item, source)
    }

    /**
     * Whether the earlier run may have renamed its temp file into place. A run marks the place it saves
     * right before the rename ([JobCursor.renameDue]); without that mark the temp file went away some
     * other way, and a file under the final name is not this job's.
     */
    private fun renameWasDue(
        item: CopyItem,
        saved: JobCursor,
    ): Boolean = !item.savesBeforeRename || saved.renameDue

    /** Whether the source has the size and time it had when the earlier run started the file. */
    private fun unchanged(
        saved: JobCursor,
        source: Entry,
    ): Boolean = source.size != null && saved.sourceSize == source.size && saved.sourceModified == source.millis()

    /** Both providers resume, and the temp length is between the saved length and the source size. */
    private fun canAppend(
        item: CopyItem,
        temp: Entry,
        saved: JobCursor,
        source: Entry,
    ): Boolean {
        val length = temp.size
        val size = source.size
        return length != null && size != null && job.mayAppend && item.provider.capabilities.resume &&
            target.capabilities.resume && length in saved.bytesDone..size
    }

    /**
     * Continues the earlier temp file; one that cannot be opened to append starts the file over. When
     * the rest does not fit the job pauses with that file kept: the saved cursor still names it.
     */
    private suspend fun append(
        item: CopyItem,
        source: Entry,
        temp: TempFile,
    ): CopyAttempt {
        val rest = source.size?.minus(temp.length)
        val full = rest != null && !space.fits(rest)
        val opened =
            if (full) {
                FsResult.Err(FsError.NoSpace)
            } else {
                withContext(NonCancellable) { target.openWrite(temp.path, WriteMode.Append, rest) }
            }
        return when (opened) {
            is FsResult.Ok -> {
                stream(item, source, temp, opened.value)
            }

            is FsResult.Err -> {
                val noSpace = opened.error == FsError.NoSpace
                if (noSpace && !placing.nameIsTaken(item)) pauseForSpace()
                item.takeBack(temp.bytesInSavedProgress)
                placing.restart(temp.path).let { if (noSpace) CopyOutcome.NameTaken(written = null) else it }
            }
        }
    }

    /**
     * Starts the file over in a new temp file with the next counter. Opening it runs to the end even
     * when the job is stopped, so the temp file always reaches [stream], which saves or deletes it.
     * A file that does not fit fails with `NoSpace`, for which the walk pauses the job.
     */
    private suspend fun fresh(
        item: CopyItem,
        source: Entry,
    ): CopyAttempt {
        if (source.size?.let { space.fits(it) } == false) return CopyOutcome.Failed(FsError.NoSpace)
        val counter = item.progress.nextTempCounter()
        val requested = item.parent.child("${InternalEntries.COPY_TEMP_PREFIX}${job.id.value}-$counter")
        val (opened, path) =
            withContext(NonCancellable) {
                val opened = openTemp(requested, source.size)
                opened to if (opened is FsResult.Ok) returnedPath(requested) else requested
            }
        return when (opened) {
            is FsResult.Err -> CopyOutcome.Failed(opened.error)
            is FsResult.Ok -> stream(item, source, TempFile(path, 0, counter), opened.value)
        }
    }

    /**
     * Opens the temp file with `Create`. A name left by a run that died before saving its counter is
     * this job's own, so it is deleted and opened again.
     */
    private suspend fun openTemp(
        path: FsPath,
        size: Long?,
    ): FsResult<Sink> {
        val opened = target.openWrite(path, WriteMode.Create, size)
        if (opened !is FsResult.Err || opened.error != FsError.AlreadyExists) return opened
        target.delete(path)
        return target.openWrite(path, WriteMode.Create, size)
    }

    /** Streams [source] into [temp] through [output] from the temp's length, then checks and renames it. */
    private suspend fun stream(
        item: CopyItem,
        source: Entry,
        temp: TempFile,
        output: Sink,
    ): CopyAttempt {
        val offset = temp.length
        val path = temp.path
        var saved =
            item.progress.cursor.copy(
                bytesDone = offset,
                tempCounter = temp.counter,
                tempPath = path,
                currentItem = item.position.encode(),
                sourceSize = source.size,
                sourceModified = source.millis(),
                renameDue = false,
                target = item.final,
                replacing = item.earlier?.replacing,
                replaced = item.earlier?.replaced == true,
            )
        val size = source.size
        val pump = Pump(item, output, offset)
        space.fileStarted(offset, size ?: 0)
        val failed: CopyAttempt? =
            try {
                if (size == null || size - offset > sizes.checkpoint) item.progress.checkpoint(saved)
                pump.run { length ->
                    saved = saved.copy(bytesDone = length)
                    item.progress.checkpoint(saved)
                }
                null
            } catch (e: CancellationException) {
                item.progress.closeAndSaveLength(output, saved, pump.length)
                throw e
            } catch (e: JobPausedException) {
                item.progress.closeAndSaveLength(output, saved, pump.length)
                throw e
            } catch (e: IOException) {
                withContext(NonCancellable) {
                    runCatching { output.close() }
                    val error = fsErrorOf(e)
                    if (placing.volumes.areGone(error)) {
                        val sinceLastSave = pump.length - saved.bytesDone
                        item.takeBack(sinceLastSave)
                        placing.saveTempAndPauseForVolume(item, saved)
                    }
                    item.takeBack(temp.bytesInSavedProgress + pump.length - offset)
                    placing.giveUp(path, e, error)
                }
            }
        return failed ?: withContext(NonCancellable) { placing.finish(item, source, saved, pump.length, temp) }
    }

    /**
     * Reads the source from [offset] into [output] and closes it. Every [CopySizes.checkpoint] bytes the sink is
     * flushed and `onFlush` saves the length. Stops at a chunk boundary when the job is stopped.
     * [length] is the temp file's length so far.
     */
    private inner class Pump(
        private val item: CopyItem,
        private val output: Sink,
        offset: Long,
    ) {
        var length = offset
            private set

        suspend fun run(onFlush: suspend (Long) -> Unit) {
            val input =
                when (val opened = item.provider.openRead(item.source, length)) {
                    is FsResult.Ok -> opened.value
                    is FsResult.Err -> throw IOException("could not open the source: ${describe(opened.error)}")
                }
            var sinceSave = 0L
            input.use {
                withContext(ioDispatcher) {
                    while (true) {
                        ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        length += read
                        sinceSave += read
                        item.progress.bytes(read.toLong(), item.source)
                        if (sinceSave >= sizes.checkpoint) {
                            output.flush()
                            onFlush(length)
                            sinceSave = 0
                        }
                    }
                    output.close()
                }
            }
        }
    }

    private suspend fun returnedPath(requested: FsPath): FsPath {
        val entry = if (target.capabilities.idAddressed) (target.stat(requested) as? FsResult.Ok)?.value else null
        return entry?.let { requested.parent().child(it.name, it.ref) } ?: requested
    }
}

private suspend fun CopyProgress.closeAndSaveLength(
    output: Sink,
    saved: JobCursor,
    length: Long,
) = withContext(NonCancellable) {
    val closed = runCatching { output.close() }.isSuccess
    runCatching { checkpoint(if (closed) saved.copy(bytesDone = length) else saved) }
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

    /** Saves [cursor], and [records] with it, in the middle of a file. */
    suspend fun checkpoint(
        cursor: JobCursor,
        records: List<JobRecord> = emptyList(),
    )

    /** Takes the next temp counter; it is saved with the next checkpoint or finished item. */
    fun nextTempCounter(): Long

    /**
     * Whether every file's place is saved right before its rename into place (a move): a run that dies
     * after the rename then knows on resume that the file under the final name is its own.
     */
    val savesBeforeRename: Boolean

    /**
     * True until a resumed run finishes its first item: that item may have been renamed into place
     * by a run that died before saving so.
     */
    val mayHaveLanded: Boolean
}
