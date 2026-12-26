package io.github.ctorres345.hemisphere.core.jobs.undo

import android.database.sqlite.SQLiteException
import androidx.room.withTransaction
import io.github.ctorres345.hemisphere.core.jobs.db.FINISHED
import io.github.ctorres345.hemisphere.core.jobs.db.PathList
import io.github.ctorres345.hemisphere.core.jobs.db.StateDatabase
import io.github.ctorres345.hemisphere.core.jobs.db.UndoEntity
import io.github.ctorres345.hemisphere.core.jobs.db.pathOrNull
import io.github.ctorres345.hemisphere.core.jobs.db.savedRequest
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.JobId
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobRequest
import io.github.ctorres345.hemisphere.core.model.UndoableJob
import io.github.ctorres345.hemisphere.core.model.encode
import java.time.Instant

/**
 * The `undo` table: the reverse of the last job that can be undone (architecture §5 "Undo"). It is written
 * when a job ends, whatever way it ended, from the records of what it did change; the one before it goes
 * then, unless a reverse job already runs from it. A reverse job is never undoable itself.
 */
internal class UndoLog(
    private val database: StateDatabase,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val dao = database.undo()

    /**
     * Job [id] wrote its last record and [save] writes its end. The undo is written before that: after a kill
     * in between the job is only `Paused`, and its Undo or its next end settles both. A reverse job still needs
     * its row until it has ended.
     */
    suspend fun ending(
        id: JobId,
        request: JobRequest,
        save: suspend () -> Unit,
    ) {
        if (request.undoId == null) ended(id, request)
        save()
        if (request.undoId != null) ended(id, request)
    }

    /**
     * Job [id] is about to be saved as cancelled. Its undo is written now, so that a kill during its cleanup does
     * not lose it, and again by [cleanedUp], which takes the returned mark.
     */
    @Suppress("SwallowedException") // As for ended().
    suspend fun cancelling(
        id: JobId,
        request: JobRequest,
    ): Long? {
        if (request.undoId == null) ended(id, request)
        return try {
            dao.newest() ?: 0
        } catch (ignored: SQLiteException) {
            null
        }
    }

    /** The cleanup of cancelled job [id] saved its last records. A job that ended since [mark] keeps its undo. */
    suspend fun cleanedUp(
        id: JobId,
        request: JobRequest,
        mark: Long?,
    ) = ended(id, request, mark)

    /**
     * Writes or drops the undo of job [id]. Best effort: when the write fails (a full disk) the job is only not
     * offered for Undo, and neither is the one before it.
     */
    @Suppress("SwallowedException") // Without the row the job is only not offered for Undo.
    private suspend fun ended(
        id: JobId,
        request: JobRequest,
        mark: Long? = null,
    ) {
        try {
            val reversed = request.undoId
            if (reversed == null) record(id, request, mark) else dao.delete(reversed)
        } catch (e: SQLiteException) {
            if (request.kind.isUndoable && mark == null) dropOlder()
        }
    }

    @Suppress("SwallowedException") // As for ended().
    private suspend fun dropOlder() {
        try {
            dao.deleteUnclaimed()
        } catch (ignored: SQLiteException) {
        }
    }

    /** The job an Undo would reverse now. */
    suspend fun last(): UndoableJob? =
        dao.lastJob()?.let { UndoableJob(JobId(it.jobId), Instant.ofEpochMilli(it.createdAt)) }

    /** The job that reverses [job], when that is the last one; [claim] it in the transaction that queues it. */
    suspend fun reverseOf(job: JobId): JobRequest? {
        val undo = dao.unclaimedOf(job.value)
        val kind = JobKind.entries.firstOrNull { it.name == undo?.kind }
        val roots = undo?.let { PathList.decode(it.payload) }.orEmpty()
        return if (undo == null || kind == null || roots.isEmpty()) {
            null
        } else {
            JobRequest(kind, roots, options = UNDO_PREFIX + undo.id, newName = undo.newName)
        }
    }

    /** Takes the undo [reverse] runs from, so that no other job does. */
    suspend fun claim(reverse: JobRequest) {
        reverse.undoId?.let { dao.claim(it) }
    }

    /** Drops what a reverse job took and no job needs any more, as after a crash right when it ended. */
    suspend fun dropLeftovers() {
        val claimed = dao.claimed()
        if (claimed.isEmpty()) return
        val needed = database.jobs().unfinished(FINISHED).mapNotNull { it.savedRequest()?.undoId }
        (claimed - needed.toSet()).forEach { dao.delete(it) }
    }

    private suspend fun record(
        id: JobId,
        request: JobRequest,
        mark: Long?,
    ) = database.withTransaction {
        val isOutdated = mark != null && (dao.newest() ?: 0) > mark
        val reverse = if (isOutdated) null else reverse(id, request)
        if (reverse != null) {
            dao.deleteUnclaimed()
            val undo =
                UndoEntity(
                    jobId = id.value,
                    kind = reverse.kind.name,
                    payload = PathList.encode(reverse.roots),
                    newName = reverse.newName,
                    createdAt = now(),
                )
            dao.copySteps(dao.insert(undo), id.value)
        }
    }

    /** What would reverse the job; `null` when it changed nothing that can be undone. Its roots are its claims. */
    private suspend fun reverse(
        id: JobId,
        request: JobRequest,
    ): JobRequest? {
        val undone =
            when {
                request.kind.isUndoable -> dao.changes(id.value) + dao.replacedToTrash(id.value)
                request.kind.writesCopies -> dao.replacedToTrash(id.value)
                else -> 0
            }
        val kind = request.kind
        return when {
            undone <= 0 -> {
                null
            }

            kind.writesCopies || kind == JobKind.Trash || kind == JobKind.Move -> {
                JobRequest(
                    JobKind.Undo,
                    claims(id, request),
                )
            }

            else -> {
                short(id, kind)
            }
        }
    }

    /**
     * What the reverse of [request] claims. The first root's volume gets the bytes, so the reverse waits its turn
     * there. For many roots it claims the folders they are in: SQLite on Android reads no row over 2 MB.
     */
    private suspend fun claims(
        id: JobId,
        request: JobRequest,
    ): List<FsPath> {
        val old = if (request.kind.writesCopies) emptyList() else request.roots.map { it.byName() }
        return if (request.roots.size > MAX_CLAIMS) {
            (old.map { it.parent() } + listOfNotNull(request.destination?.byName())).distinct()
        } else {
            old + landed(id, request)
        }
    }

    private suspend fun short(
        id: JobId,
        kind: JobKind,
    ): JobRequest? {
        val step = dao.firstStep(id.value)
        val made = pathOrNull(step?.path.orEmpty())?.byName()
        return when {
            made == null -> null
            kind == JobKind.Rename -> JobRequest(JobKind.Rename, listOf(made), newName = step?.detail)
            kind == JobKind.CreateFile -> JobRequest(JobKind.UndoNewFile, listOf(made))
            else -> JobRequest(JobKind.UndoNewFolder, listOf(made))
        }
    }

    /** The entries right in the destination the job wrote or merged into, also those Keep both renamed. */
    private suspend fun landed(
        id: JobId,
        request: JobRequest,
    ): List<FsPath> {
        val destination = request.destination?.byName() ?: return emptyList()
        val named = request.createdNames.map(destination::child)
        val sources = request.roots.mapTo(mutableSetOf()) { it.encode() }
        val landed = named.toMutableSet()
        var after = 0L
        do {
            val page = dao.landed(id.value, after, PAGE)
            page.filter { it.source in sources }.forEach { row -> pathOrNull(row.path)?.let { landed += it.byName() } }
            after = page.lastOrNull()?.id ?: after
        } while (page.size == PAGE)
        return landed.toList()
    }

    private companion object {
        const val PAGE = 1000
        const val MAX_CLAIMS = 1000
    }
}

private const val UNDO_PREFIX = "undo:"

/** The row of the `undo` table a reverse job runs from; `null` for every other job. */
internal val JobRequest.undoId: Long?
    get() = options.takeIf { it.startsWith(UNDO_PREFIX) }?.removePrefix(UNDO_PREFIX)?.toLongOrNull()

/**
 * This place by its names alone. A saved ref follows its entry, so it would find an entry that was moved
 * again, or take a trashed one for what has its old name.
 */
internal fun FsPath.byName(): FsPath = FsPath(volume, segments, null, caseInsensitive, idAddressed)
