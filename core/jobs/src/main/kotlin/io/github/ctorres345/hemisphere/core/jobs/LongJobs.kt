package io.github.ctorres345.hemisphere.core.jobs

import android.database.sqlite.SQLiteException
import io.github.ctorres345.hemisphere.core.model.JobId
import io.github.ctorres345.hemisphere.core.model.JobState
import io.github.ctorres345.hemisphere.core.model.JobStatus

/**
 * Whether this job needs the app kept alive: a long job that runs, waits for its turn or waits for the
 * user's answer. Short jobs never do, and a paused or finished job has nothing to keep running.
 */
val JobState.keepsAppAlive: Boolean
    get() =
        !kind.isShort &&
            (status == JobStatus.Queued || status == JobStatus.Running || status == JobStatus.WaitingForConflict)

/**
 * Pauses every long job that [keepsAppAlive], and returns their ids. The ones waiting for their turn go
 * first, so none of them starts in a slot that a running one frees. A running job may still be stopping
 * when this returns: [JobQueue.observe] shows it as `Paused` once its progress is saved. A pause that
 * cannot be saved does not hold back the others; it is thrown at the end.
 */
suspend fun JobQueue.pauseLongJobs(): Set<JobId> {
    val active = observe().value.filter { it.keepsAppAlive }.sortedBy { it.status != JobStatus.Queued }
    var failure: SQLiteException? = null
    active.forEach {
        try {
            pause(it.id)
        } catch (e: SQLiteException) {
            failure = failure ?: e
        }
    }
    failure?.let { throw it }
    return active.mapTo(mutableSetOf()) { it.id }
}
