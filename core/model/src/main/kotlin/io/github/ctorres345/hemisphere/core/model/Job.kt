package io.github.ctorres345.hemisphere.core.model

import java.time.Instant

/** A job's id in the queue. Ids grow with each enqueue, so they also give the queue's order. */
@JvmInline
value class JobId(
    val value: Long,
)

/**
 * What a job does (architecture §4). Short jobs run at once and never wait behind a long job;
 * long jobs share the per-volume limit.
 */
enum class JobKind(
    val isShort: Boolean,
) {
    Copy(isShort = false),
    Move(isShort = false),
    Trash(isShort = false),
    Delete(isShort = false),
    Restore(isShort = false),

    /** Deletes Trash items for good; [Delete] never touches the Trash folder. */
    DeleteFromTrash(isShort = false),

    /** Writes what an archive, its one root, holds into a new folder of the destination: [JobRequest.newName]. */
    Extract(isShort = false),

    /** Packs its roots into one new zip in the destination, called [JobRequest.newName]. */
    Compress(isShort = false),

    /**
     * Writes files that another app sent into the destination. A root has the name that a file gets, in a folder that
     * does not exist; [JobRequest.options] says where to read it.
     */
    Receive(isShort = false),
    Rename(isShort = true),
    CreateFolder(isShort = true),
    CreateFile(isShort = true),

    /** Reverses a delete, a move, or what a copy replaced. A rename is reversed by a [Rename]. */
    Undo(isShort = false),

    /** Reverses a [CreateFolder]. */
    UndoNewFolder(isShort = true),

    /** Reverses a [CreateFile]. */
    UndoNewFile(isShort = true),
    ;

    /** Whether a job of this kind can be undone while it still runs. Of a copy only what it replaced comes back. */
    val isUndoable: Boolean
        get() = this == Move || this == Trash || this == Rename || this == CreateFolder || this == CreateFile

    /** Whether it only adds files to its destination, so that what it replaced is all there is to undo. */
    val writesCopies: Boolean get() = this == Copy || this == Extract || this == Compress || this == Receive

    /** Whether everything it does is a delete that nothing can undo. */
    val isPermanentDelete: Boolean get() = this == Delete || this == DeleteFromTrash
}

/** `Queued → Running → (Paused | WaitingForConflict) → Done | Failed | Cancelled` (architecture §4). */
enum class JobStatus {
    Queued,
    Running,
    Paused,
    WaitingForConflict,
    Done,
    Failed,
    Cancelled,
    ;

    /** Done, Failed and Cancelled: the job no longer claims its paths. */
    val isFinished: Boolean get() = this == Done || this == Failed || this == Cancelled
}

/** Items and bytes done; a total is `null` until the counting pass knows it. */
data class JobProgress(
    val itemsDone: Long = 0,
    val itemsTotal: Long? = null,
    val bytesDone: Long = 0,
    val bytesTotal: Long? = null,
) {
    /** Percent done by bytes, or by items for a job without any; `null` until the total is known. */
    val percent: Int?
        get() {
            val bytes = bytesTotal ?: 0
            val (done, total) = if (bytes > 0) bytesDone to bytes else itemsDone to (itemsTotal ?: 0)
            return if (total > 0) (done.toDouble() / total * FULL).toInt().coerceIn(0, FULL) else null
        }

    private companion object {
        const val FULL = 100
    }
}

/**
 * What a job asks for. [roots] are the entries the job reads or changes; [destination] is the
 * folder it writes into, if any. [options] is the job's own saved text (for a reverse job, what it
 * undoes). [newName] is a rename's new name, which the queue claims next to each root, or the
 * folder an [JobKind.Extract] or the zip a [JobKind.Compress] makes in its destination.
 */
data class JobRequest(
    val kind: JobKind,
    val roots: List<FsPath>,
    val destination: FsPath? = null,
    val options: String = "",
    val newName: String? = null,
) {
    init {
        require(roots.isNotEmpty()) { "A job needs at least one root" }
    }

    /** The names of the entries the job makes right in its [destination]. */
    val createdNames: List<String>
        get() =
            when (kind) {
                JobKind.Extract, JobKind.Compress -> listOfNotNull(newName)
                else -> roots.mapNotNull { it.name }
            }
}

/**
 * One job as the progress chip and the queue sheet show it. [error] is the message of a failed or paused job,
 * or of the first item a done job could not do; [itemsFailed] counts those items. [originalsKept] counts the files a
 * move copied whose original it could not delete, so they are in both places; [error] is why when no item failed.
 * [roots] and [destination] are the request's, so a screen can tell which folders the job changed; both
 * are empty for a saved job whose request cannot be read. [conflict] is what a `WaitingForConflict` job
 * asks. A job paused before the answer keeps it, and asks again once it runs. [needsVolumeConfirmation] is set on a
 * paused job when the user has to say that the card now mounted is the one the job was using, before it can resume.
 * [failureSeen] is set once the user was shown that a job [hasFailures]. [currentItem] is the entry it works on; of a
 * failed [JobKind.Compress] it is the one that could not be read, or null when something else went wrong.
 */
data class JobState(
    val id: JobId,
    val kind: JobKind,
    val status: JobStatus,
    val progress: JobProgress = JobProgress(),
    val currentItem: FsPath? = null,
    val error: String? = null,
    val roots: List<FsPath> = emptyList(),
    val destination: FsPath? = null,
    val conflict: JobConflict? = null,
    val needsVolumeConfirmation: Boolean = false,
    val itemsFailed: Int = 0,
    val originalsKept: Int = 0,
    val failureSeen: Boolean = false,
) {
    /** Whether the job ended with something not done: all of it, some of its items, or the originals of a move. */
    val hasFailures: Boolean
        get() = status == JobStatus.Failed || (status == JobStatus.Done && itemsFailed + originalsKept > 0)

    /** Whether all that went wrong is that a move left originals behind. */
    val hasOnlyKeptOriginals: Boolean
        get() = status == JobStatus.Done && itemsFailed == 0 && originalsKept > 0
}

/** This request as the queue shows it right after [id] is saved. */
fun JobRequest.queuedState(id: JobId): JobState =
    JobState(id, kind, JobStatus.Queued, roots = roots, destination = destination)

/** A finished job that can be undone, and when it finished. */
data class UndoableJob(
    val id: JobId,
    val finishedAt: Instant,
)

/** The answer to an enqueue. [InUse] means a job that is not finished claims an overlapping path; nothing is stored. */
sealed interface EnqueueResult {
    data class Accepted(
        val id: JobId,
    ) : EnqueueResult

    data object InUse : EnqueueResult
}
