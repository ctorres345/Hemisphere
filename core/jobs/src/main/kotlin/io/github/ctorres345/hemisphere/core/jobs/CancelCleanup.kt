package io.github.ctorres345.hemisphere.core.jobs

import io.github.ctorres345.hemisphere.core.jobs.db.JobsDao
import io.github.ctorres345.hemisphere.core.jobs.db.savedCursor
import io.github.ctorres345.hemisphere.core.model.JobId
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Runs [JobRunner.discard] for a job that just ended `Cancelled`, from the cursor its row saved.
 * It runs in the queue's scope, off the queue's lock, so a slow delete never holds other changes.
 */
internal class CancelCleanup(
    private val dao: JobsDao,
    private val runners: Map<JobKind, JobRunner>,
    private val scope: CoroutineScope,
) {
    fun after(
        id: JobId,
        request: JobRequest?,
    ) {
        val runner = request?.let { runners[it.kind] } ?: return
        scope.launch {
            @Suppress("TooGenericExceptionCaught", "SwallowedException") // Best effort, see JobRunner.discard.
            try {
                val row = dao.byId(id.value) ?: return@launch
                runner.discard(request, row.savedCursor())
            } catch (e: CancellationException) {
                throw e
            } catch (ignored: Exception) {
            }
        }
    }
}
