package io.github.ctorres345.hemisphere.core.jobs

import android.database.sqlite.SQLiteException
import io.github.ctorres345.hemisphere.core.jobs.db.FailuresDao
import io.github.ctorres345.hemisphere.core.model.JobId

/**
 * What the queue shows of the items its jobs could not do and the originals its moves could not delete, and
 * which jobs' failures the user has seen. A seen mark that could not be written (a full disk) is kept to write
 * on the queue's next change. Used under the queue's lock only.
 */
internal class FailureLog(
    private val dao: FailuresDao,
) {
    private val unsavedSeen = mutableSetOf<JobId>()

    /** What each job left undone, without the reason, which its row has. Jobs that did everything are not in it. */
    suspend fun counts(): Map<JobId, FailedItems> {
        val failed = dao.counts().associate { it.jobId to it.items }
        val kept = dao.jobsThatKept().associateWith { dao.keptCountOf(it) }
        return (failed.keys + kept.keys).associate { JobId(it) to FailedItems(failed[it] ?: 0, kept[it] ?: 0) }
    }

    /** What job [id] left undone, or null when that is nothing, or it cannot be read. */
    @Suppress("SwallowedException") // The job still ends; it only does not say what it left out.
    suspend fun of(id: JobId): FailedItems? =
        try {
            val count = dao.countOf(id.value)
            val kept = dao.keptCountOf(id.value)
            when {
                count > 0 -> FailedItems(count, kept, dao.firstDetailOf(id.value))
                kept > 0 -> FailedItems(count, kept, dao.firstKeptDetailOf(id.value))
                else -> null
            }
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

/**
 * How many items a job could not do, how many originals a move copied but could not delete, and what the first
 * record says: a failed item's, else a kept original's.
 */
internal data class FailedItems(
    val count: Int,
    val originalsKept: Int,
    val reason: String? = null,
)
