package io.github.ctorres345.hemisphere.core.jobs

import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.JobId
import io.github.ctorres345.hemisphere.core.model.JobProgress
import io.github.ctorres345.hemisphere.core.model.JobRequest

/**
 * Runs one kind of job (copy, move, and so on). Later tickets bind one per `JobKind` into the
 * `Map<JobKind, JobRunner>` multibinding with [JobKindKey].
 *
 * Returning means the job is Done; throwing [JobFailedException] means Failed, and throwing
 * [JobPausedException] means Paused, for the user to resume. Pause and cancel
 * arrive as coroutine cancellation: stop at the next chunk boundary and rethrow it. A job is never
 * resumed on its own after process death.
 */
fun interface JobRunner {
    suspend fun run(job: JobContext)

    /**
     * Cleans up after a job that ended `Cancelled`, from its saved [cursor] (a copy deletes its
     * temp file). The queue calls it once the status is written, also for a job cancelled while
     * paused, when no runner is running. Best effort: a failure here changes nothing.
     */
    suspend fun discard(
        request: JobRequest,
        cursor: JobCursor,
    ) = Unit

    /**
     * What the queue calls for a job that ended `Cancelled`: [discard], then the records the
     * cleanup has to leave (a move's source it kept, say), which the queue saves with the job.
     */
    suspend fun cancelled(
        request: JobRequest,
        cursor: JobCursor,
    ): List<JobRecord> {
        discard(request, cursor)
        return emptyList()
    }
}

/** What a runner sees of its job, and how it saves its place. */
interface JobContext {
    val id: JobId
    val request: JobRequest

    /** Where the last run stopped; the default cursor for a new job. */
    val cursor: JobCursor

    /** The progress the last run saved; all zero for a new job. */
    val savedProgress: JobProgress

    /** Whether the saved temp file may be continued; `false` when its card was pulled since ([VolumeGuard]). */
    val mayAppend: Boolean get() = true

    /** Updates the live progress. Saved to `state.db` at most once a second. */
    suspend fun progress(
        progress: JobProgress,
        currentItem: FsPath?,
    )

    /**
     * An item finished: saves [cursor], [progress] and [records] in one transaction, so a crash
     * never leaves finished items without their records.
     */
    suspend fun itemFinished(
        cursor: JobCursor,
        progress: JobProgress,
        records: List<JobRecord> = emptyList(),
    )

    /**
     * Saves [cursor] and [progress] in the middle of an item (a temp file was made, or `bytesDone`
     * moved on after a flush). Like [itemFinished], it completes even when the job is being stopped,
     * so a runner calls it from its cancellation path to save where the pause landed.
     */
    suspend fun checkpoint(
        cursor: JobCursor,
        progress: JobProgress,
    ) = itemFinished(cursor, progress)
}

/**
 * A job's saved place (architecture §4): the relative path of the last finished item in the
 * ordinal depth-first walk, `bytesDone` of the current file, the temp counter that only goes up,
 * and the current temp file's path as the provider returned it. [currentItem] is the walk position
 * of the file that temp file belongs to, and [sourceSize] and [sourceModified] (epoch
 * milliseconds) its source as it was when its copy started, so a resume continues only that file
 * and only if it did not change meanwhile. [renameDue] marks the place a move saves right before
 * it renames that temp file into place, so only that save lets a later step take the file under
 * the final name for the job's own. Positions are the runner's own text.
 */
data class JobCursor(
    val lastItem: String? = null,
    val bytesDone: Long = 0,
    val tempCounter: Long = 0,
    val tempPath: FsPath? = null,
    val currentItem: String? = null,
    val sourceSize: Long? = null,
    val sourceModified: Long? = null,
    val renameDue: Boolean = false,
)

/**
 * One row that outlives the job: a failure, a skip, a Replace, an Undo step, or what a move did to
 * its source. A move's Undo step has the moved entry's new [path] and its old path, `FsPath.encode`d,
 * as [detail] (a rename's has the old name). [RecordType.SourceKept] has a source the move kept and
 * why; after an Undo step for the same source it means the file was only copied.
 * [RecordType.SourceFolderRemoved] has a source folder a move emptied and removed, with the folder
 * its files went to as [detail]; that folder may have existed before (folders merge).
 */
data class JobRecord(
    val type: RecordType,
    val path: FsPath,
    val detail: String? = null,
)

enum class RecordType { Failure, Skip, Replace, UndoStep, SourceKept, SourceFolderRemoved }

/**
 * A runner's way to pause its own job with a message for the user, when only the user can clear what
 * stops it (a full destination, a pulled card). The runner saves its place first, as for any other pause.
 * With [needsVolumeConfirmation] the user has to confirm the card before the job runs.
 */
class JobPausedException(
    message: String,
    val needsVolumeConfirmation: Boolean = false,
) : Exception(message)

/** A runner's way to fail its job with a message for the user. */
class JobFailedException(
    message: String,
) : Exception(message)
