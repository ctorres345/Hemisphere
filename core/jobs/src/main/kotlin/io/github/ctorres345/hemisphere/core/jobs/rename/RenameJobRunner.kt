package io.github.ctorres345.hemisphere.core.jobs.rename

import io.github.ctorres345.hemisphere.core.fs.FileSystemProvider
import io.github.ctorres345.hemisphere.core.fs.VolumeRepository
import io.github.ctorres345.hemisphere.core.jobs.InternalEntries
import io.github.ctorres345.hemisphere.core.jobs.JobContext
import io.github.ctorres345.hemisphere.core.jobs.JobCursor
import io.github.ctorres345.hemisphere.core.jobs.JobFailedException
import io.github.ctorres345.hemisphere.core.jobs.JobRecord
import io.github.ctorres345.hemisphere.core.jobs.JobRunner
import io.github.ctorres345.hemisphere.core.jobs.RecordType
import io.github.ctorres345.hemisphere.core.jobs.VolumeLocks
import io.github.ctorres345.hemisphere.core.jobs.conflict.Incoming
import io.github.ctorres345.hemisphere.core.jobs.conflict.NameConflicts
import io.github.ctorres345.hemisphere.core.jobs.conflict.Placement
import io.github.ctorres345.hemisphere.core.jobs.db.StateDatabase
import io.github.ctorres345.hemisphere.core.jobs.fail
import io.github.ctorres345.hemisphere.core.jobs.orFail
import io.github.ctorres345.hemisphere.core.jobs.trash.entries
import io.github.ctorres345.hemisphere.core.jobs.undo.UndoProblem
import io.github.ctorres345.hemisphere.core.jobs.undo.left
import io.github.ctorres345.hemisphere.core.jobs.undo.problemAt
import io.github.ctorres345.hemisphere.core.jobs.undo.undoId
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.EntryKey
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.JobProgress
import io.github.ctorres345.hemisphere.core.model.JobRequest
import io.github.ctorres345.hemisphere.core.model.JobStatus
import io.github.ctorres345.hemisphere.core.model.VolumeLimits
import io.github.ctorres345.hemisphere.core.model.asConflictSide
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * Renames the request's one root to its `newName` (architecture §4 "Rename"). A short job: it runs
 * at once, holding its volume's job lock so the mount scan never sees it half done.
 *
 * A case-only rename (`a.txt` to `A.txt` on a volume that folds case) goes through the temp name
 * `.hemisphere-rename-<job>`, because some file systems ignore a rename that only changes case. The
 * volume's limits may not say that it folds case (Android's internal storage), so the rename goes that
 * way on every volume, unless the folder lists the new name as another entry. The temp path is saved
 * before the first step and again as the provider returned it, so a kill between the steps can be
 * finished from the cursor (see [RenameRecovery]). Once the temp path is saved, both steps run even if
 * the job is being stopped, and so does a resumed job's finish, so a pause never leaves the file hidden.
 *
 * A resumed job with a saved temp path finishes from it before the name is checked again, since
 * the file may be hidden until then. A name taken by another entry is a conflict that offers Skip and
 * Keep both; it is asked outside the volume's lock, so other jobs there go on while the user decides.
 * The Undo of a rename is a rename too, but it fails on a taken name or a changed entry.
 */
internal class RenameJobRunner
    @Inject
    constructor(
        private val volumes: VolumeRepository,
        private val locks: VolumeLocks,
        database: StateDatabase,
    ) : JobRunner {
        private val dao = database.jobs()
        private val undo = database.undo()

        override suspend fun run(job: JobContext) {
            val entry = job.request.roots.single()
            val newName = job.request.newName ?: throw JobFailedException(NO_NAME)
            volumes.awaitVolume(entry.volume)
            val provider = volumes.providerFor(entry.volume).orFail()
            val temp = job.cursor.tempPath
            if (temp != null) {
                // The file may be hidden under the temp, so a pause must not stop this part.
                withContext(NonCancellable) {
                    locks.withVolumes(
                        setOf(entry.volume),
                    ) { RenameSteps(job, provider, entry, newName).finishFrom(temp) }
                }
                return
            }
            val limits = volumes.limitsFor(entry.volume).orFail()
            InternalEntries.checkName(newName, limits)?.fail()
            val undoId = job.request.undoId
            if (undoId != null) stopIfChanged(provider, entry, undoId)
            if (provider.changesOnlyCase(entry, newName, limits)) {
                locks.withVolumes(setOf(entry.volume)) { RenameSteps(job, provider, entry, newName).throughTemp() }
            } else if (undoId != null) {
                val steps = RenameSteps(job, provider, entry, newName)
                val renamed = locks.withVolumes(setOf(entry.volume)) { steps.direct() }
                if (!renamed) throw JobFailedException(UndoProblem.TAKEN)
            } else {
                direct(job, provider, limits)
            }
        }

        /** An Undo asks nothing: it stops when the entry is not the one the first rename left. */
        private suspend fun stopIfChanged(
            provider: FileSystemProvider,
            entry: FsPath,
            undoId: Long,
        ) {
            val left = undo.steps(undoId, limit = 1, offset = 0).firstOrNull()?.left()
            provider.problemAt(entry, left)?.let { throw JobFailedException(it.text) }
        }

        private suspend fun direct(
            job: JobContext,
            provider: FileSystemProvider,
            limits: VolumeLimits,
        ) {
            val entry = job.request.roots.single()
            val side = provider.stat(entry).orFail().asConflictSide()
            val incoming = Incoming(entry, job.request.newName.orEmpty(), side, entry.parent())
            val places = NameConflicts(job, provider, limits, oldFiles = null).placesFor(incoming)
            var renamed = false
            while (!renamed) {
                renamed =
                    when (val place = places.next()) {
                        is Placement.Write -> {
                            locks.withVolumes(setOf(entry.volume)) {
                                RenameSteps(job, provider, entry, place.name).direct()
                            }
                        }

                        is Placement.Skip -> {
                            val skipped = JobRecord(RecordType.Skip, entry)
                            return job.itemFinished(JobCursor(), JobProgress(1, 1), listOf(skipped))
                        }

                        Placement.NoName -> {
                            FsError.AlreadyExists.fail()
                        }
                    }
            }
        }

        /**
         * A rename cancelled between its steps (it was paused after a kill, then cancelled) gets its
         * old name back, or else `Recovered <job>`, so the file is never left hidden; then its saved temp
         * path is forgotten, so "Clear finished" can remove it.
         */
        override suspend fun discard(
            request: JobRequest,
            cursor: JobCursor,
        ) {
            val temp = cursor.tempPath ?: return
            val entry = request.roots.single()
            val provider = (volumes.providerFor(entry.volume) as? FsResult.Ok)?.value ?: return
            val oldName = entry.name.orEmpty()
            val job =
                temp.name
                    .orEmpty()
                    .removePrefix(InternalEntries.RENAME_TEMP_PREFIX)
                    .toLongOrNull() ?: 0L
            locks.withVolumes(setOf(entry.volume)) {
                val shown =
                    when (val state = provider.tempState(temp)) {
                        TempState.Gone -> {
                            true
                        }

                        is TempState.Unknown -> {
                            false
                        }

                        is TempState.Present -> {
                            (oldName.isNotEmpty() && provider.rename(state.path, oldName) is FsResult.Ok) ||
                                provider.renameToRecovered(state.path, job)
                        }
                    }
                if (shown) dao.clearTempPath(job, CANCELLED)
            }
        }

        private companion object {
            const val NO_NAME = "A rename needs a new name"
            val CANCELLED = listOf(JobStatus.Cancelled.name)
        }
    }

/**
 * Whether renaming [entry] to [newName] gives the same entry other letter case, and not the name of
 * another entry, which some volumes allow. Where the [limits] fold case that name fails the job, as folded
 * keys cannot tell the two entries apart in a conflict question. Else the limits decide only when the folder
 * cannot be listed, as they may say that a volume keeps case apart when it does not. Only the listing may
 * answer: once [newName] itself was asked for, Android 13 fails about 1 in 50 of the folder renames that
 * follow with `NotFound` (HEM-110).
 */
private suspend fun FileSystemProvider.changesOnlyCase(
    entry: FsPath,
    newName: String,
    limits: VolumeLimits,
): Boolean {
    val old = entry.name
    val sameLetters =
        old != null && old != newName &&
            EntryKey.of(entry.volume, listOf(old), true) == EntryKey.of(entry.volume, listOf(newName), true)
    if (!sameLetters) return false
    val names = entries(entry.parent(), missingIsEmpty = false)?.map { it.name }
    val another = names?.let { old in it && newName in it } ?: !limits.caseInsensitive
    if (another && limits.caseInsensitive) FsError.AlreadyExists.fail()
    return !another
}

/** Whether an entry in [folder] has exactly this [name]; `null` when the folder cannot be listed. */
private suspend fun FileSystemProvider.lists(
    folder: FsPath,
    name: String,
): Boolean? = entries(folder, missingIsEmpty = false)?.any { it.name == name }

private class RenameSteps(
    private val job: JobContext,
    private val provider: FileSystemProvider,
    private val entry: FsPath,
    private val newName: String,
) {
    /**
     * `false` when the name is taken. Not stopped by a pause either: a rename that reached the disk must
     * save its Undo step.
     */
    suspend fun direct(): Boolean =
        withContext(NonCancellable) {
            val renamed = provider.rename(entry, newName)
            val taken = renamed == FsResult.Err(FsError.AlreadyExists)
            if (!taken) {
                val now = renamed.orFail()
                done(entry.parent().child(now.name, now.ref), now)
            }
            !taken
        }

    /**
     * Once the temp path is saved, both steps run even if the job is being stopped: a pause that
     * landed after the first rename reached the disk would otherwise leave the file hidden. For the
     * same reason a failed save of the provider's temp path (a full disk) does not stop the second
     * step; saving its end then fails the job if the disk is still full.
     */
    suspend fun throughTemp() {
        val tempName = InternalEntries.RENAME_TEMP_PREFIX + job.id.value
        val intended = entry.parent().child(tempName)
        job.checkpoint(JobCursor(tempPath = intended), JobProgress())
        withContext(NonCancellable) {
            val first =
                when (val moved = provider.rename(entry, tempName)) {
                    is FsResult.Ok -> moved.value
                    is FsResult.Err -> undoFirstStep(intended, moved.error)
                }
            val temp = intended.parent().child(first.name, first.ref)
            // Any failed save (not only SQLite's) must still let the second step run.
            runCatching { job.checkpoint(JobCursor(tempPath = temp), JobProgress()) }
            second(temp)
        }
    }

    /**
     * Resumes from a saved temp path. When it holds no temp, either the kill came before the first
     * step (the entry still has its old name, so the rename starts again) or after the second (the
     * new name is there). An error that says neither fails the job with that error. The new name is asked
     * for only once the old one is gone, for the reason in [changesOnlyCase].
     */
    suspend fun finishFrom(temp: FsPath) {
        when (val state = provider.tempState(temp)) {
            is TempState.Present -> second(state.path)
            is TempState.Unknown -> state.error.fail()
            TempState.Gone -> resumeWithoutTemp()
        }
    }

    private suspend fun resumeWithoutTemp() {
        if (entryAt(entry)?.name == entry.name) return throughTemp()
        val renamed = entryAt(target())
        if (renamed?.name != newName) FsError.NotFound.fail()
        done(entry.parent().child(renamed.name, renamed.ref), renamed)
    }

    /**
     * Renames the temp to the new name, then reads the folder, as a provider may report the name it was
     * asked for. If the rename fails, or the entry has another name, the entry gets its old name back and
     * the saved temp path is cleared, so the file is not left hidden.
     */
    private suspend fun second(temp: FsPath) {
        when (val renamed = provider.rename(temp, newName)) {
            is FsResult.Ok -> {
                val now = temp.parent().child(renamed.value.name, renamed.value.ref)
                if (renamed.value.name == newName && provider.lists(temp.parent(), newName) != false) {
                    done(now, renamed.value)
                } else {
                    restore(now)
                    throw JobFailedException(NAME_NOT_KEPT)
                }
            }

            is FsResult.Err -> {
                restore(temp)
                renamed.error.fail()
            }
        }
    }

    /**
     * Gives the entry its old name back, or else `Recovered <job>`, and then forgets the temp path,
     * so a failed rename never leaves the file hidden for the rest of the session. Only when both
     * fail does the temp path stay saved, for the mount scan.
     */
    private suspend fun restore(path: FsPath) {
        val back = entry.name?.let { provider.rename(path, it) } is FsResult.Ok
        // A failed save must not hide the error that stopped the rename.
        if (back ||
            provider.renameToRecovered(path, job.id.value)
        ) {
            runCatching { job.checkpoint(JobCursor(), JobProgress()) }
        }
    }

    /**
     * Fails with [error] after the first step. A provider may report an error for a rename that reached the
     * disk, so a file found under the temp name is brought back; with none there, the temp path is forgotten.
     */
    private suspend fun undoFirstStep(
        intended: FsPath,
        error: FsError,
    ): Nothing {
        when (val state = provider.tempState(intended)) {
            is TempState.Present -> restore(state.path)
            is TempState.Unknown -> Unit
            TempState.Gone -> runCatching { job.checkpoint(JobCursor(), JobProgress()) }
        }
        error.fail()
    }

    private suspend fun done(
        renamed: FsPath,
        now: Entry,
    ) {
        val undo = JobRecord(RecordType.UndoStep, renamed, entry.name, now.asConflictSide())
        job.itemFinished(JobCursor(), JobProgress(itemsDone = 1, itemsTotal = 1), listOf(undo))
    }

    private fun target(): FsPath = entry.parent().child(newName)

    /** The entry at [path], `null` when there is none; any other error fails the job with it. */
    private suspend fun entryAt(path: FsPath): Entry? =
        when (val found = provider.stat(path)) {
            is FsResult.Ok -> found.value
            is FsResult.Err -> if (found.error == FsError.NotFound) null else found.error.fail()
        }

    private companion object {
        const val NAME_NOT_KEPT = "The file system did not keep the new name"
    }
}
