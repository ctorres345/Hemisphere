package io.github.ctorres345.hemisphere.core.jobs

import android.database.sqlite.SQLiteException
import io.github.ctorres345.hemisphere.core.jobs.db.JobsDao
import io.github.ctorres345.hemisphere.core.model.JobId
import io.github.ctorres345.hemisphere.core.model.JobStatus

/**
 * Writes and shows the queue's statuses. One it could not write (a full disk) is kept in memory to write again on the
 * queue's next change. Never retried in a loop: one failed try ends a pass, so a disk that stays
 * full costs one write per change. Lost if the process dies first: the row then keeps its old
 * status (a `Running` row comes back `Paused`). Used under the queue's lock only.
 */
internal class UnsavedStatuses(
    private val dao: JobsDao,
    private val show: (JobId, JobStatus, String?) -> Unit,
) {
    private val pending = linkedMapOf<JobId, Kept>()

    /** Writes [status] for job [id], then shows it. */
    suspend fun write(
        id: JobId,
        status: JobStatus,
        error: String? = null,
    ) {
        dao.setStatus(id.value, status.name, error)
        drop(id)
        show(id, status, error)
    }

    /** Like [write], but a failed write is shown anyway and kept to write on the next change. */
    @Suppress("SwallowedException") // Kept, and written on the next change.
    suspend fun writeOrKeep(
        id: JobId,
        status: JobStatus,
        error: String?,
    ) {
        try {
            write(id, status, error)
        } catch (e: SQLiteException) {
            showAndKeep(id, status, error)
        }
    }

    /** Shows [status] for job [id] at once and keeps it to write, replacing an older unsaved one. */
    fun showAndKeep(
        id: JobId,
        status: JobStatus,
        error: String?,
    ) {
        putLast(id, Kept(status, error))
        show(id, status, error)
    }

    /** Forgets job [id]'s unsaved status: a newer one was written, or its row is gone. */
    fun drop(id: JobId) {
        pending.remove(id)
    }

    /** Writes the kept statuses, oldest first, until one write fails. */
    @Suppress("SwallowedException") // The status stays kept; the next change tries again.
    suspend fun save() {
        val iterator = pending.entries.iterator()
        while (iterator.hasNext()) {
            val (id, kept) = iterator.next()
            try {
                dao.setStatus(id.value, kept.status.name, kept.error)
            } catch (e: SQLiteException) {
                return
            }
            iterator.remove()
        }
    }

    private fun putLast(
        id: JobId,
        kept: Kept,
    ) {
        pending.remove(id)
        pending[id] = kept
    }

    private data class Kept(
        val status: JobStatus,
        val error: String?,
    )
}
