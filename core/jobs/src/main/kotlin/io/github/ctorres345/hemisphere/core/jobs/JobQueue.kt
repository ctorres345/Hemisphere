package io.github.ctorres345.hemisphere.core.jobs

import io.github.ctorres345.hemisphere.core.model.ConflictChoice
import io.github.ctorres345.hemisphere.core.model.ConflictId
import io.github.ctorres345.hemisphere.core.model.EnqueueResult
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.JobId
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobRequest
import io.github.ctorres345.hemisphere.core.model.JobState
import io.github.ctorres345.hemisphere.core.model.UndoableJob
import kotlinx.coroutines.flow.StateFlow

/**
 * The job queue (architecture §4, ADR 0005). Jobs are saved in `state.db`, so they survive the app
 * being killed: on start a `Running` or `WaitingForConflict` job becomes `Paused`, and nothing resumes on
 * its own.
 */
interface JobQueue {
    /**
     * Saves and schedules [request], unless a job that is not finished claims an overlapping path
     * (one path is the other or an ancestor of it, compared by `EntryKey`). Then nothing is stored
     * and the answer is [EnqueueResult.InUse] ("In use by a job").
     *
     * Claims: each root is exclusive, and so is each entry a copy or move creates in the
     * destination (`destination/<root name>`). The destination folder itself is shared: two jobs
     * may write into one folder, but no job may change that folder or an ancestor while another
     * writes into it.
     */
    suspend fun enqueue(request: JobRequest): EnqueueResult

    /**
     * Runs [block], which changes [paths] without a job, while they are its own: it claims each one as a job
     * claims a root, so [enqueue] answers [EnqueueResult.InUse] for a job that overlaps. Returns `null`, and
     * [block] does not run, when a job that is not finished or another claim overlaps. A claim is not saved: it
     * ends with [block]. For changes another device makes, such as an upload to the FTP server; what the user does
     * in the app is a job.
     */
    suspend fun <T : Any> withClaim(
        paths: List<FsPath>,
        block: suspend () -> T,
    ): T?

    /**
     * Returns once [observe] shows the jobs saved by an earlier run of the app; until then it is empty. It also
     * returns when they cannot be read now: then a later call loads them.
     */
    suspend fun awaitSavedJobs()

    /** Every saved job, oldest first, with live progress. */
    fun observe(): StateFlow<List<JobState>>

    /** Stops a running job at its next chunk boundary, or holds a queued one. */
    suspend fun pause(id: JobId)

    /**
     * Puts a paused job back in the queue. One paused with `VolumeUnavailable` goes on only when its
     * volumes are mounted and the item it stopped in looks as recorded; else it is `Paused` again.
     * When a volume was only matched by capacity the job is `Paused` with
     * [JobState.needsVolumeConfirmation], until the user confirms the card: then pass [sameVolume].
     */
    suspend fun resume(
        id: JobId,
        sameVolume: Boolean = false,
    )

    /**
     * Answers [conflict], the one job [id] waits on, and lets the job go on. With [applyToAll] the
     * answer also covers the job's later conflicts that offer it, except that a Replace given for a
     * volume with Trash asks again before it deletes for good. The last such answer wins. `false`, and
     * nothing changes, when the job does not wait on [conflict] (any more) or it does not offer [choice].
     */
    suspend fun resolve(
        id: JobId,
        conflict: ConflictId,
        choice: ConflictChoice,
        applyToAll: Boolean = false,
    ): Boolean

    /** Stops a job for good. A finished job is left as it is. */
    suspend fun cancel(id: JobId)

    /**
     * The last job that can be undone, if any: a delete to Trash, move, rename or new folder that changed
     * something, or a copy or move whose Replace sent a file to Trash. How long it is offered is the caller's rule.
     */
    suspend fun undoable(): UndoableJob?

    /**
     * Queues the job that reverses job [id], which is the last one that can be undone, or one that is not
     * finished ([JobKind.isUndoable]): that one is cancelled first, and only what it finished is reversed. Taken
     * once: a second call returns `null`, as when there is nothing to undo. [EnqueueResult.InUse] leaves it to be
     * tried again. The reverse job never overwrites: it fails when an entry was changed or moved since.
     */
    suspend fun undo(id: JobId): EnqueueResult?

    /**
     * Saves that the user was shown that jobs [ids] failed, or left items out ([JobState.failureSeen]), so that no
     * later run of the app shows them as news. A job without failures is left as it is.
     */
    suspend fun markFailuresSeen(ids: Set<JobId>)

    /**
     * Removes Done, Failed and Cancelled jobs and their records. Undo rows are kept, and so is a
     * finished rename whose temp path is still saved: it is the only record of a hidden file, so it
     * stays until the mount scan settles it. So does a finished copy or move whose temp file is still
     * on a card that is out: without its row nothing would ever delete that file.
     */
    suspend fun clearFinished()
}
