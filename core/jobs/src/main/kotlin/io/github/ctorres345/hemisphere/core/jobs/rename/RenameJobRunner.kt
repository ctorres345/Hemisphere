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
import io.github.ctorres345.hemisphere.core.jobs.copy.describe
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.EntryKey
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.JobProgress
import io.github.ctorres345.hemisphere.core.model.JobRequest
import io.github.ctorres345.hemisphere.core.model.VolumeLimits
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * Renames the request's one root to its `newName` (architecture §4 "Rename"). A short job: it runs
 * at once, holding its volume's job lock so the mount scan never sees it half done.
 *
 * A case-only rename (`a.txt` to `A.txt` on a case-insensitive volume) goes through the temp name
 * `.hemisphere-rename-<job>`, because some file systems ignore a rename that only changes case. The
 * temp path is saved before the first step and again as the provider returned it, so a kill
 * between the steps can be finished from the cursor (see [RenameRecovery]). Once the first step is
 * done the second runs even if the job is being stopped, so a pause never leaves the file hidden.
 *
 * A name taken by another entry fails the job for now; HEM-48 turns it into a conflict.
 */
internal class RenameJobRunner
    @Inject
    constructor(
        private val volumes: VolumeRepository,
        private val locks: VolumeLocks,
    ) : JobRunner {
        override suspend fun run(job: JobContext) {
            val entry = job.request.roots.single()
            val newName = job.request.newName ?: throw JobFailedException(NO_NAME)
            val provider = volumes.providerFor(entry.volume).orFail()
            val limits = volumes.limitsFor(entry.volume).orFail()
            val refused = InternalEntries.checkName(newName, limits)
            if (refused != null) throw JobFailedException(describe(refused))
            locks.withVolumes(setOf(entry.volume)) {
                val step = RenameSteps(job, provider, entry, newName)
                val temp = job.cursor.tempPath
                when {
                    temp != null -> step.finishFrom(temp)
                    isCaseOnly(entry, newName, limits) -> step.throughTemp()
                    else -> step.direct()
                }
            }
        }

        /**
         * A rename cancelled between its steps (it was paused after a kill, then cancelled) gets its
         * old name back, so the file is never left hidden; if that fails the mount scan names it
         * `Recovered <job>`.
         */
        override suspend fun discard(
            request: JobRequest,
            cursor: JobCursor,
        ) {
            val temp = cursor.tempPath ?: return
            val entry = request.roots.single()
            val provider = (volumes.providerFor(entry.volume) as? FsResult.Ok)?.value ?: return
            locks.withVolumes(setOf(entry.volume)) {
                if (provider.isRenameTemp(temp)) entry.name?.let { provider.rename(temp, it) }
            }
        }

        private fun <T> FsResult<T>.orFail(): T =
            when (this) {
                is FsResult.Ok -> value
                is FsResult.Err -> throw JobFailedException(describe(error))
            }

        private companion object {
            const val NO_NAME = "A rename needs a new name"
        }
    }

/** Whether renaming [entry] to [newName] only changes the case: same key on this volume, other text. */
internal fun isCaseOnly(
    entry: FsPath,
    newName: String,
    limits: VolumeLimits,
): Boolean {
    val old = entry.name ?: return false
    return old != newName &&
        EntryKey.of(entry.volume, listOf(old), limits.caseInsensitive) ==
        EntryKey.of(entry.volume, listOf(newName), limits.caseInsensitive)
}

/** Whether [path] still exists under a rename temp name (on an id-addressed volume the ref may have moved on). */
internal suspend fun FileSystemProvider.isRenameTemp(path: FsPath): Boolean {
    val found = (stat(path) as? FsResult.Ok)?.value ?: return false
    return found.name.startsWith(InternalEntries.RENAME_TEMP_PREFIX)
}

/** The steps of one rename job; see [RenameJobRunner]. */
private class RenameSteps(
    private val job: JobContext,
    private val provider: FileSystemProvider,
    private val entry: FsPath,
    private val newName: String,
) {
    suspend fun direct() {
        val renamed = provider.rename(entry, newName).orFail()
        done(entry.parent().child(renamed.name, renamed.ref))
    }

    suspend fun throughTemp() {
        val tempName = InternalEntries.RENAME_TEMP_PREFIX + job.id.value
        val intended = entry.parent().child(tempName)
        job.checkpoint(JobCursor(tempPath = intended), JobProgress())
        val first = provider.rename(entry, tempName).orFail()
        withContext(NonCancellable) {
            val temp = intended.parent().child(first.name, first.ref)
            job.checkpoint(JobCursor(tempPath = temp), JobProgress())
            second(temp)
        }
    }

    /**
     * Resumes from a saved temp path. When it holds no temp (the kill came before the first step),
     * the entry is still under its old name, so the rename starts again; when the new name is
     * already there, the second step had landed.
     */
    suspend fun finishFrom(temp: FsPath) {
        when {
            provider.isRenameTemp(temp) -> withContext(NonCancellable) { second(temp) }
            nameAt(entry) == entry.name -> throughTemp()
            nameAt(target()) == newName -> done(target())
            else -> throw JobFailedException(describe(FsError.NotFound))
        }
    }

    /** Renames the temp to the new name; on failure tries the old name, so the file is not left hidden. */
    private suspend fun second(temp: FsPath) {
        when (val renamed = provider.rename(temp, newName)) {
            is FsResult.Ok -> {
                if (renamed.value.name != newName) throw JobFailedException(NAME_NOT_KEPT)
                done(temp.parent().child(renamed.value.name, renamed.value.ref))
            }

            is FsResult.Err -> {
                entry.name?.let { provider.rename(temp, it) }
                throw JobFailedException(describe(renamed.error))
            }
        }
    }

    private suspend fun done(renamed: FsPath) {
        // The Undo step: where the entry is now, and the name it had (HEM-52 reads it).
        val undo = JobRecord(RecordType.UndoStep, renamed, entry.name)
        job.itemFinished(JobCursor(), JobProgress(itemsDone = 1, itemsTotal = 1), listOf(undo))
    }

    private fun target(): FsPath = entry.parent().child(newName)

    private suspend fun nameAt(path: FsPath): String? = (provider.stat(path) as? FsResult.Ok)?.value?.name

    private fun FsResult<Entry>.orFail() =
        when (this) {
            is FsResult.Ok -> value
            is FsResult.Err -> throw JobFailedException(describe(error))
        }

    private companion object {
        const val NAME_NOT_KEPT = "The file system did not keep the new name"
    }
}
