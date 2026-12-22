package io.github.ctorres345.hemisphere.feature.jobs

import android.database.sqlite.SQLiteException
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.ctorres345.hemisphere.core.domain.jobs.CancelJobUseCase
import io.github.ctorres345.hemisphere.core.domain.jobs.ClearFinishedUseCase
import io.github.ctorres345.hemisphere.core.domain.jobs.ObserveJobsUseCase
import io.github.ctorres345.hemisphere.core.domain.jobs.PauseJobUseCase
import io.github.ctorres345.hemisphere.core.domain.jobs.ResumeJobUseCase
import io.github.ctorres345.hemisphere.core.mvi.MviViewModel
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Shows the job queue on every screen and passes the user's pause, resume and cancel to it. */
@HiltViewModel
class QueueViewModel
    @Inject
    constructor(
        observeJobs: ObserveJobsUseCase,
        private val pauseJob: PauseJobUseCase,
        private val resumeJob: ResumeJobUseCase,
        private val cancelJob: CancelJobUseCase,
        private val clearFinished: ClearFinishedUseCase,
    ) : MviViewModel<QueueUiState, QueueIntent, QueueResult>(QueueUiState(), ::reduce) {
        init {
            viewModelScope.launch {
                observeJobs().collect { emit(QueueResult.JobsLoaded(it)) }
            }
        }

        override fun onIntent(intent: QueueIntent) {
            when (intent) {
                QueueIntent.Open -> emit(QueueResult.SheetOpened)
                QueueIntent.Close -> emit(QueueResult.SheetClosed)
                is QueueIntent.Pause -> change { pauseJob(intent.id) }
                is QueueIntent.Resume -> change { resumeJob(intent.id) }
                is QueueIntent.ConfirmCard -> change { resumeJob(intent.id, sameCard = true) }
                is QueueIntent.Cancel -> change { cancelJob(intent.id) }
                QueueIntent.ClearFinished -> change { clearFinished() }
            }
        }

        private fun change(action: suspend () -> Unit) {
            viewModelScope.launch {
                val saved =
                    try {
                        action()
                        true
                    } catch (_: SQLiteException) {
                        false
                    }
                emit(QueueResult.ChangeEnded(saved))
            }
        }
    }
