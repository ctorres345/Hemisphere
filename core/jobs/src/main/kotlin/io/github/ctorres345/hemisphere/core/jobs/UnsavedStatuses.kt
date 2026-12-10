package io.github.ctorres345.hemisphere.core.jobs

import android.database.sqlite.SQLiteException
import io.github.ctorres345.hemisphere.core.jobs.db.JobsDao
import io.github.ctorres345.hemisphere.core.model.JobId
import io.github.ctorres345.hemisphere.core.model.JobStatus

/**
 * Statuses the queue shows but could not write (a full disk), kept in memory to write again on the
 * queue's next change. Never retried in a loop: one failed try ends a pass, so a disk that stays
 * full costs one write per change. Lost if the process dies first: the row then keeps its old
 * status (a `Running` row comes back `Paused`). Used under the queue's lock only.
 */
internal class UnsavedStatuses(
    private val dao: JobsDao,
) {
    private val pending = linkedMapOf<JobId, Pair<JobStatus, String?>>()

    /** Keeps [status] for job [id], replacing an older unsaved one. */
    fun keep(
        id: JobId,
        status: JobStatus,
        error: String?,
    ) {
        pending.remove(id)
        pending[id] = status to error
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
            val (id, ended) = iterator.next()
            try {
                dao.setStatus(id.value, ended.first.name, ended.second)
            } catch (e: SQLiteException) {
                return
            }
            iterator.remove()
        }
    }
}
