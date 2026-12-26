package io.github.ctorres345.hemisphere.feature.jobs

import android.database.sqlite.SQLiteException
import io.github.ctorres345.hemisphere.core.domain.jobs.UnlockJobUseCase
import io.github.ctorres345.hemisphere.core.model.ArchivePassword
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.JobState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** The part of [QueueViewModel] that runs the password dialog. */
internal class JobPasswords(
    private val scope: CoroutineScope,
    private val unlockJob: UnlockJobUseCase,
    private val asked: () -> JobPassword?,
    private val emit: (QueueResult) -> Unit,
) {
    private var checking: Job? = null

    /** Tries [password] on the archive that is asked about. */
    fun tryOne(password: ArchivePassword) {
        val question = asked()
        if (question == null || question.isChecking) return
        emit(QueueResult.Password.Submitted)
        checking?.cancel()
        checking =
            scope.launch {
                val results = resultsOf(question.job, password)
                // Its job may have gone meanwhile, and the dialog with it: this is no answer for another job's.
                val isStillAsked = asked()?.job?.id == question.job.id
                results.filter { isStillAsked || it !is QueueResult.Password }.forEach(emit)
            }
    }

    fun leave() {
        checking?.cancel()
        emit(QueueResult.Password.Closed)
    }

    private suspend fun resultsOf(
        job: JobState,
        password: ArchivePassword,
    ): List<QueueResult> =
        try {
            when (val opened = unlockJob(job, password)) {
                is FsResult.Err -> listOf(QueueResult.Password.Refused(opened.error))
                is FsResult.Ok -> listOf(QueueResult.Password.Closed)
            }
        } catch (_: SQLiteException) {
            // The archive is open, but the queue could not save that the job goes on.
            listOf(QueueResult.Password.Closed, QueueResult.ChangeEnded(saved = false))
        }
}
