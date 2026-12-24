package io.github.ctorres345.hemisphere.core.jobs

import android.database.sqlite.SQLiteException
import io.github.ctorres345.hemisphere.core.jobs.db.FailuresDao
import io.github.ctorres345.hemisphere.core.model.JobId

/**
 * What the queue shows of the items its jobs could not do, and which jobs' failures the user has seen. A seen mark
 * that could not be written (a full disk) is kept to write on the queue's next change. Used under the queue's
 * lock only.
 */
internal class FailureLog(
    private val dao: FailuresDao,
) {
    private val unsavedSeen = mutableSetOf<JobId>()

    suspend fun counts(): Map<JobId, Int> = dao.counts().associate { JobId(it.jobId) to it.items }

    /** The items job [id] could not do, or null when there are none, or they cannot be read. */
    @Suppress("SwallowedException") // The job still ends; it only does not say what it left out.
    suspend fun of(id: JobId): FailedItems? =
        try {
            val count = dao.countOf(id.value)
            if (count > 0) FailedItems(count, dao.firstDetailOf(id.value)) else null
        } catch (e: SQLiteException) {
            null
        }

    suspend fun seen(ids: Set<JobId>) {
        unsavedSeen += ids
        save()
    }

    /** Writes the kept marks until one write fails. */
    @Suppress("SwallowedException") // The mark stays kept; the next change tries again.
    suspend fun save() {
        val iterator = unsavedSeen.iterator()
        while (iterator.hasNext()) {
            try {
                dao.setSeen(iterator.next().value)
            } catch (e: SQLiteException) {
                return
            }
            iterator.remove()
        }
    }
}

/** How many items a job could not do, and what the first one's record says. */
internal data class FailedItems(
    val count: Int,
    val reason: String?,
)
