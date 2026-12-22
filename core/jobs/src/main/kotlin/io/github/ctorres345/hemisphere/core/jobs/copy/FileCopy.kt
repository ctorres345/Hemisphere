package io.github.ctorres345.hemisphere.core.jobs.copy

import io.github.ctorres345.hemisphere.core.fs.FileSystemProvider
import io.github.ctorres345.hemisphere.core.fs.Sink
import io.github.ctorres345.hemisphere.core.fs.WriteMode
import io.github.ctorres345.hemisphere.core.fs.fsErrorOf
import io.github.ctorres345.hemisphere.core.jobs.InternalEntries
import io.github.ctorres345.hemisphere.core.jobs.JobContext
import io.github.ctorres345.hemisphere.core.jobs.JobCursor
import io.github.ctorres345.hemisphere.core.jobs.JobPausedException
import io.github.ctorres345.hemisphere.core.jobs.JobVolumes
import io.github.ctorres345.hemisphere.core.jobs.describe
import io.github.ctorres345.hemisphere.core.jobs.pauseForVolume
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
 * Any failure deletes the temp file, so nothing half-written ever has the final name.
 *
 * A stop (pause or cancel, or the job's own pause when [space] runs out) lands at a chunk boundary:
 * the sink is closed and the temp file's length saved in the cursor, so a resume can continue it
 * and a cancel can delete it. A card pulled in the middle of a file pauses the job the same way
 * ([JobVolumes]), and its temp file is continued only with [mayAppend].
 */
internal class FileCopy(
    private val job: JobContext,
    private val target: FileSystemProvider,
    private val space: CopySpace,
    private val volumes: JobVolumes,
    private val ioDispatcher: CoroutineDispatcher,
    private val sizes: CopySizes,
) {
    private class Item(
        val provider: FileSystemProvider,
        val source: FsPath,
        val name: String,
        val parent: FsPath,
        val position: WalkPosition,
        val progress: CopyProgress,
    ) {
        suspend fun takeBack(bytes: Long) = progress.bytes(-bytes, source)
    }

    private sealed interface Attempt {
        data object Done : Attempt

        data object Restart : Attempt

        data class Failed(
            val error: FsError,
        ) : Attempt
    }

    private class TempFile(
        val path: FsPath,
        val length: Long,
        val counter: Long,
        val bytesInSavedProgress: Long = 0,
    )

    private val buffer = ByteArray(sizes.chunk)

    /** Copies [entry] into [parent]; `null` when it landed, else why it failed. */
    @Suppress("LongParameterList") // One file's place in the walk; grouped into Item right away.
    suspend fun copy(
        provider: FileSystemProvider,
        source: FsPath,
        entry: Entry,
        parent: FsPath,
        position: WalkPosition,
        resume: JobCursor?,
        progress: CopyProgress,
    ): FsError? {
        val item = Item(provider, source, entry.name, parent, position, progress)
        var result = attempt(item, entry, resume)
        if (result == Attempt.Restart) {
            val now = (provider.stat(source) as? FsResult.Ok)?.value
            result = now?.let { attempt(item, it, resume = null) } ?: Attempt.Failed(FsError.NotFound)
        }
        return when (result) {
            Attempt.Done -> null
            is Attempt.Failed -> if (result.error == FsError.NoSpace) outOfSpace(item, entry) else result.error
            Attempt.Restart -> FsError.Io("the source changed or a write was short twice")
        }
    }

    /**
     * Why [source] did not land on a full destination. More room never helps a file whose name is
     * taken, so that one fails like any other taken name; `null` when an earlier run put it there.
     */
    private suspend fun outOfSpace(
        item: Item,
        source: Entry,
    ): FsError? =
        when {
            item.progress.mayHaveLanded && landed(item, source, checkTime = true) -> null
            target.has(item.parent.child(item.name)) -> FsError.AlreadyExists
            else -> FsError.NoSpace
        }

    /**
     * One try at the file, from [source] as it is now. With [resume] it continues the earlier run's
     * temp file when it can, and counts the file as done when that run renamed it in place but died
     * before saving so (no temp file, and the final file has the source's size).
     */
    private suspend fun attempt(
        item: Item,
        source: Entry,
        resume: JobCursor?,
    ): Attempt {
        val temp = resume?.tempPath ?: return fresh(item, source)
        val same = unchanged(resume, source)
        val stat = target.stat(temp)
        // On an id-addressed volume a temp path renamed into place resolves to the final file.
        val tempEntry = (stat as? FsResult.Ok)?.value?.takeIf { it.name.startsWith(InternalEntries.COPY_TEMP_PREFIX) }
        return when {
            stat is FsResult.Err && stat.error != FsError.NotFound -> {
                target.deleteTemp(temp)
                item.takeBack(resume.bytesDone)
                Attempt.Failed(stat.error)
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
     * done if the source is unchanged; a move's own copy of a source that changed since is deleted
     * and the file started over, so it never blocks its own name.
     */
    private suspend fun noTemp(
        item: Item,
        source: Entry,
        resume: JobCursor,
        same: Boolean,
    ): Attempt {
        val due = renameWasDue(item, resume)
        if (same && due && landed(item, source)) return Attempt.Done
        if (due && item.progress.savesBeforeRename) {
            val final = item.parent.child(item.name)
            val stale = (target.stat(final) as? FsResult.Ok)?.value
            if (stale?.kind == Entry.Kind.File && stale.size == resume.sourceSize) target.delete(final)
        }
        item.takeBack(resume.bytesDone)
        return fresh(item, source)
    }

    /**
     * Whether the earlier run may have renamed its temp file into place. A move marks the place it saves
     * right before the rename ([JobCursor.renameDue]); without that mark the temp file went away some
     * other way, and a file under the final name is not this job's.
     */
    private fun renameWasDue(
        item: Item,
        saved: JobCursor,
    ): Boolean = !item.progress.savesBeforeRename || saved.renameDue

    /** Whether the source has the size and time it had when the earlier run started the file. */
    private fun unchanged(
        saved: JobCursor,
        source: Entry,
    ): Boolean = source.size != null && saved.sourceSize == source.size && saved.sourceModified == source.millis()

    /** Both providers resume, and the temp length is between the saved length and the source size. */
    private fun canAppend(
        item: Item,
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
     * The final file is there with [source]'s size and, when [checkTime], with the time this job sets
     * (never true on a destination that cannot set times).
     */
    private suspend fun landed(
        item: Item,
        source: Entry,
        checkTime: Boolean = false,
    ): Boolean {
        val final = (target.stat(item.parent.child(item.name)) as? FsResult.Ok)?.value
        val timeMatches = !checkTime || (target.capabilities.setTimes && final?.modified == source.modified)
        return final?.kind == Entry.Kind.File && final.size == source.size && timeMatches
    }

    /**
     * Continues the earlier temp file; one that cannot be opened to append starts the file over. When
     * the rest does not fit the job pauses with that file kept: the saved cursor still names it.
     */
    private suspend fun append(
        item: Item,
        source: Entry,
        temp: TempFile,
    ): Attempt {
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
                if (noSpace && !target.has(item.parent.child(item.name))) pauseForSpace()
                item.takeBack(temp.bytesInSavedProgress)
                if (noSpace) discard(temp.path, FsError.AlreadyExists) else restart(temp.path)
            }
        }
    }

    /**
     * Starts the file over in a new temp file with the next counter. Opening it runs to the end even
     * when the job is stopped, so the temp file always reaches [stream], which saves or deletes it.
     * A file that does not fit fails with `NoSpace`, for which the walk pauses the job.
     */
    private suspend fun fresh(
        item: Item,
        source: Entry,
    ): Attempt {
        if (source.size?.let { space.fits(it) } == false) return Attempt.Failed(FsError.NoSpace)
        val counter = item.progress.nextTempCounter()
        val requested = item.parent.child("${InternalEntries.COPY_TEMP_PREFIX}${job.id.value}-$counter")
        val (opened, path) =
            withContext(NonCancellable) {
                val opened = openTemp(requested, source.size)
                opened to if (opened is FsResult.Ok) returnedPath(requested) else requested
            }
        return when (opened) {
            is FsResult.Err -> Attempt.Failed(opened.error)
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
        item: Item,
        source: Entry,
        temp: TempFile,
        output: Sink,
    ): Attempt {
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
            )
        val size = source.size
        val pump = Pump(item, output, offset)
        space.fileStarted(offset, size ?: 0)
        val failed: Attempt? =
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
                    if (volumes.areGone(error)) {
                        val sinceLastSave = pump.length - saved.bytesDone
                        item.takeBack(sinceLastSave)
                        saveTempAndPauseForVolume(item, saved)
                    }
                    item.takeBack(temp.bytesInSavedProgress + pump.length - offset)
                    discard(path, error)
                }
            }
        return failed ?: withContext(NonCancellable) { finish(item, source, saved, pump.length, temp) }
    }

    /**
     * Reads the source from [offset] into [output] and closes it. Every [CopySizes.checkpoint] bytes the sink is
     * flushed and `onFlush` saves the length. Stops at a chunk boundary when the job is stopped.
     * [length] is the temp file's length so far.
     */
    private inner class Pump(
        private val item: Item,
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

    /**
     * Checks the closed temp file and the source, then renames into place and sets the time. The
     * caller runs it to the end even when the job is stopped, so a stop never strands the temp file
     * or records a file that already landed as failed. [saved] is the file's place with its temp file;
     * a move saves it right before the rename and drops it again when the rename fails, so a resume
     * never takes a file of another job's making under the final name for its own.
     */
    private suspend fun finish(
        item: Item,
        source: Entry,
        saved: JobCursor,
        written: Long,
        temp: TempFile,
    ): Attempt {
        val tempSize = (target.stat(temp.path) as? FsResult.Ok)?.value?.size
        val now = (item.provider.stat(item.source) as? FsResult.Ok)?.value
        val sourceSame = now != null && now.size == source.size && now.millis() == source.millis()
        val whole = tempSize == written && (source.size == null || written == source.size)
        val bytesInProgress = temp.bytesInSavedProgress + written - temp.length
        if (!sourceSame || !whole) {
            if (volumes.areGone()) saveTempAndPauseForVolume(item, saved.copy(bytesDone = written))
            item.takeBack(bytesInProgress)
            return restart(temp.path)
        }
        if (item.progress.savesBeforeRename) item.progress.checkpoint(saved.copy(bytesDone = written, renameDue = true))
        return renameIntoPlace(item, source, saved.copy(bytesDone = written), bytesInProgress)
    }

    private suspend fun saveTempAndPauseForVolume(
        item: Item,
        saved: JobCursor,
    ): Nothing {
        item.progress.checkpoint(saved)
        pauseForVolume()
    }

    private suspend fun renameIntoPlace(
        item: Item,
        source: Entry,
        saved: JobCursor,
        bytesInProgress: Long,
    ): Attempt {
        val temp = checkNotNull(saved.tempPath)
        return when (val renamed = target.rename(temp, item.name)) {
            is FsResult.Err -> {
                if (volumes.areGone(renamed.error)) {
                    saveTempAndPauseForVolume(item, saved.copy(renameDue = item.progress.savesBeforeRename))
                }
                if (item.progress.savesBeforeRename) item.progress.checkpoint(item.progress.cursor)
                val alreadyThere =
                    renamed.error == FsError.AlreadyExists && item.progress.mayHaveLanded &&
                        landed(item, source, checkTime = true)
                if (alreadyThere) {
                    target.delete(temp)
                    Attempt.Done
                } else {
                    item.takeBack(bytesInProgress)
                    discard(temp, renamed.error)
                }
            }

            is FsResult.Ok -> {
                val modified = source.modified
                if (modified != null && target.capabilities.setTimes) {
                    target.setTimes(item.parent.child(renamed.value.name, renamed.value.ref), modified)
                }
                Attempt.Done
            }
        }
    }

    private suspend fun returnedPath(requested: FsPath): FsPath {
        val entry = if (target.capabilities.idAddressed) (target.stat(requested) as? FsResult.Ok)?.value else null
        return entry?.let { requested.parent().child(it.name, it.ref) } ?: requested
    }

    private suspend fun restart(temp: FsPath): Attempt {
        target.delete(temp)
        return Attempt.Restart
    }

    private suspend fun discard(
        temp: FsPath,
        error: FsError,
    ): Attempt {
        target.delete(temp)
        return Attempt.Failed(error)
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

private suspend fun FileSystemProvider.has(path: FsPath): Boolean = stat(path) is FsResult.Ok

private fun Entry.millis(): Long? = modified?.toEpochMilli()
