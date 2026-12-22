package io.github.ctorres345.hemisphere.core.jobs

import android.database.sqlite.SQLiteException
import io.github.ctorres345.hemisphere.core.jobs.db.JobsDao
import io.github.ctorres345.hemisphere.core.jobs.db.savedCursor
import io.github.ctorres345.hemisphere.core.jobs.db.toEntity
import io.github.ctorres345.hemisphere.core.jobs.undo.UndoLog
import io.github.ctorres345.hemisphere.core.model.JobId
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/**
 * Runs [JobRunner.cancelled] for a job that just ended `Cancelled`, from the cursor its row saved,
 * and saves the records it returns. The job's temp file is held back from the mount scan until then
 * ([LeftoverTemps.hold]). A job that `Failed` only gets its leftover temp file deleted.
 * What the job did change is then offered for Undo ([UndoLog]).
 * It runs in the queue's scope, off the queue's lock, so a slow delete never holds other changes.
 */
internal class CancelCleanup(
    private val dao: JobsDao,
    private val runners: Map<JobKind, JobRunner>,
    private val leftovers: LeftoverTemps,
    private val undoLog: UndoLog,
    private val scope: CoroutineScope,
) {
    private val running = ConcurrentHashMap.newKeySet<Job>()

    /**
     * Ends [id] as cancelled: [save] writes the status, then the runner cleans up. The temp file is held
     * before the write, so the mount scan never deletes it first.
     */
    suspend fun cancelled(
        id: JobId,
        request: JobRequest?,
        save: suspend () -> Unit,
    ) {
        leftovers.hold(id)
        val undo = request?.let { undoLog.cancelling(id, it) }
        save()
        val runner = request?.let { runners[it.kind] } ?: return releaseLater(id)
        val cleanup =
            scope.launch {
                @Suppress("TooGenericExceptionCaught", "SwallowedException") // Best effort, see JobRunner.discard.
                try {
                    val row = dao.byId(id.value) ?: return@launch
                    val records = runner.cancelled(request, row.savedCursor())
                    if (records.isNotEmpty()) dao.insertRecords(records.map { it.toEntity(id) })
                } catch (e: CancellationException) {
                    throw e
                } catch (ignored: Exception) {
                }
                undoLog.cleanedUp(id, request, undo)
                release(id)
            }
        running += cleanup
        cleanup.invokeOnCompletion { running -= cleanup }
    }

    /** Waits until every cancelled job so far is cleaned up. Never call it under the queue's lock. */
    suspend fun await() = running.forEach { it.join() }

    /** Deletes the temp file a job that ended left behind. */
    fun releaseLater(id: JobId) {
        scope.launch { release(id) }
    }

    @Suppress("SwallowedException") // Best effort: the temp file goes at the volume's next mount.
    private suspend fun release(id: JobId) {
        try {
            leftovers.release(id)
        } catch (ignored: SQLiteException) {
        }
    }
}
