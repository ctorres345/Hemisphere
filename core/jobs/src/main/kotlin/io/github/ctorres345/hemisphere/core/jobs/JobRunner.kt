package io.github.ctorres345.hemisphere.core.jobs

import io.github.ctorres345.hemisphere.core.model.ConflictChoice
import io.github.ctorres345.hemisphere.core.model.ConflictDetails
import io.github.ctorres345.hemisphere.core.model.ConflictSide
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
     * Saves [cursor], [progress] and [records] in the middle of an item (a temp file was made, or
     * `bytesDone` moved on after a flush). Like [itemFinished], it completes even when the job is being stopped,
     * so a runner calls it from its cancellation path to save where the pause landed.
     */
    suspend fun checkpoint(
        cursor: JobCursor,
        progress: JobProgress,
        records: List<JobRecord> = emptyList(),
    )

    /**
     * What the user answered about [source] while its item is unfinished, or `null`. It outlives a
     * pause and a restart, until [itemFinished]; a folder's kept name lives as long as the job.
     */
    fun conflictOf(source: FsPath): AskedConflict?

    /**
     * Asks the user about a taken name and waits: the job is `WaitingForConflict` until the answer. An
     * "apply to all" answer given earlier answers at once, when it covers this conflict. A pause or
     * cancel while it waits is a cancellation as anywhere else, so save the place first, and never
     * hold a volume's lock here.
     */
    suspend fun ask(conflict: ConflictDetails): ConflictChoice

    /** Saves the [name] a Keep both answer about [source] picked. Call it before writing under that name. */
    suspend fun keepName(
        source: FsPath,
        name: String,
    )
}

/** A conflict the job asked about: its [choice] (`null` until answered) and the name Keep both picked. */
data class AskedConflict(
    val details: ConflictDetails,
    val choice: ConflictChoice?,
    val keptName: String?,
)

/**
 * A job's saved place (architecture §4): the relative path of the last finished item in the
 * ordinal depth-first walk, `bytesDone` of the current file, the temp counter that only goes up,
 * and the current temp file's path as the provider returned it. [currentItem] is the walk position
 * of the file that temp file belongs to, and [sourceSize] and [sourceModified] (epoch
 * milliseconds) its source as it was when its copy started, so a resume continues only that file
 * and only if it did not change meanwhile. [renameDue] marks the place a move saves right before
 * it renames that temp file into place, so only that save lets a later step take the file under
 * the final name for the job's own. [target] is the final path of [currentItem], which a Keep both
 * answer may have renamed. [replacing] is the removal of the old file there that a Replace started: the
 * Trash id it goes to, or [PERMANENT]; [replaced] is set once it is gone and recorded. Positions are the
 * runner's own text.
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
    val target: FsPath? = null,
    val replacing: String? = null,
    val replaced: Boolean = false,
) {
    /** This place with nothing left of the item it stopped in. */
    fun betweenItems(): JobCursor = JobCursor(lastItem = lastItem, tempCounter = tempCounter)

    companion object {
        /** [replacing] of an old file deleted for good, on a volume without Trash. */
        const val PERMANENT = "permanent"
    }
}

/**
 * One row that outlives the job: a failure, a skip, a Replace, an Undo step, or what a move did to
 * its source. A move's Undo step has the moved entry's new [path] and its old path, `FsPath.encode`d,
 * as [detail] (a rename's has the old name). [RecordType.SourceKept] has a source the move kept and
 * why; after an Undo step for the same source it means the file was only copied.
 * [RecordType.SourceFolderRemoved] has a source folder a move emptied and removed, with the folder
 * its files went to as [detail]; that folder may have existed before (folders merge).
 * [RecordType.Skip] has the source a conflict answer left out. [RecordType.Replace] has the old file a
 * Replace removed, with its Trash id as [detail] (`null`: deleted for good). It is written before the new
 * file takes the name; a [RecordType.Failure] after it says that the new file never did. A copy's Undo step
 * has no [detail]: it is the new file that took a replaced one's name.
 * [RecordType.FolderMade] has a folder a move made in the destination, with its source folder as [detail].
 * [left] is the entry at [path] as an Undo step left it, so Undo can tell whether it changed since.
 */
data class JobRecord(
    val type: RecordType,
    val path: FsPath,
    val detail: String? = null,
    val left: ConflictSide? = null,
)

enum class RecordType { Failure, Skip, Replace, UndoStep, SourceKept, SourceFolderRemoved, FolderMade }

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
