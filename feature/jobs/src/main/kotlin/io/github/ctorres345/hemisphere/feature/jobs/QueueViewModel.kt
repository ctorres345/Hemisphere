package io.github.ctorres345.hemisphere.feature.jobs

import android.database.sqlite.SQLiteException
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.ctorres345.hemisphere.core.domain.jobs.CancelJobUseCase
import io.github.ctorres345.hemisphere.core.domain.jobs.ClearFinishedUseCase
import io.github.ctorres345.hemisphere.core.domain.jobs.MarkFailuresSeenUseCase
import io.github.ctorres345.hemisphere.core.domain.jobs.ObserveJobsUseCase
import io.github.ctorres345.hemisphere.core.domain.jobs.PauseJobUseCase
import io.github.ctorres345.hemisphere.core.domain.jobs.ResolveConflictUseCase
import io.github.ctorres345.hemisphere.core.domain.jobs.ResumeJobUseCase
import io.github.ctorres345.hemisphere.core.domain.jobs.UnlockJobUseCase
import io.github.ctorres345.hemisphere.core.mvi.MviViewModel
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Shows the job queue on every screen and passes the user's changes and conflict answers to it. */
@HiltViewModel
class QueueViewModel
    @Inject
    @Suppress("LongParameterList") // One use case per action (architecture §6.2), and Hilt fills them in.
    constructor(
        observeJobs: ObserveJobsUseCase,
        private val pauseJob: PauseJobUseCase,
        private val resumeJob: ResumeJobUseCase,
        private val cancelJob: CancelJobUseCase,
        private val clearFinished: ClearFinishedUseCase,
        private val resolveConflict: ResolveConflictUseCase,
        private val markFailuresSeen: MarkFailuresSeenUseCase,
        unlockJob: UnlockJobUseCase,
    ) : MviViewModel<QueueUiState, QueueIntent, QueueResult>(QueueUiState(), ::reduce) {
        private val passwords = JobPasswords(viewModelScope, unlockJob, { state.value.password }, ::emit)

        init {
            viewModelScope.launch {
                observeJobs().collect { emit(QueueResult.JobsLoaded(it)) }
            }
        }

        @Suppress("CyclomaticComplexMethod") // One branch per intent, each a single call.
        override fun onIntent(intent: QueueIntent) {
            when (intent) {
                QueueIntent.Open -> emit(QueueResult.SheetOpened)
                QueueIntent.Close -> closeAndMarkFailuresSeen()
                is QueueIntent.Pause -> change { pauseJob(intent.id) }
                is QueueIntent.Resume -> change { resumeJob(intent.id) }
                is QueueIntent.ConfirmCard -> change { resumeJob(intent.id, sameCard = true) }
                is QueueIntent.Cancel -> change { cancelJob(intent.id) }
                QueueIntent.ClearFinished -> change { clearFinished() }
                is QueueIntent.ShowQuestion -> emit(QueueResult.QuestionShown(intent.id))
                is QueueIntent.EnterPassword -> emit(QueueResult.Password.Asked(intent.id))
                is QueueIntent.Unlock -> passwords.tryOne(intent.password)
                QueueIntent.LeavePassword -> passwords.leave()
                QueueIntent.AnswerLater -> emit(QueueResult.QuestionLeft)
                is QueueIntent.SetApplyToAll -> emit(QueueResult.ApplyToAllSet(intent.on))
                is QueueIntent.Answer -> answer(intent)
            }
        }

        private fun closeAndMarkFailuresSeen() {
            val failed =
                state.value.finished
                    .filter { it.isNewFailure }
                    .mapTo(mutableSetOf()) { it.state.id }
            emit(QueueResult.SheetClosed)
            if (failed.isEmpty()) return
            viewModelScope.launch {
                try {
                    markFailuresSeen(failed)
                } catch (_: SQLiteException) {
                    return@launch
                }
            }
        }

        private fun answer(answer: QueueIntent.Answer) =
            save {
                val taken = resolveConflict(answer.id, answer.conflict, answer.choice, answer.applyToAll)
                QueueResult.Answered(answer.conflict, taken)
            }

        private fun change(action: suspend () -> Unit) =
            save {
                action()
                QueueResult.ChangeEnded(saved = true)
            }

        private fun save(action: suspend () -> QueueResult) {
            viewModelScope.launch {
                val result =
                    try {
                        action()
                    } catch (_: SQLiteException) {
                        QueueResult.ChangeEnded(saved = false)
                    }
                emit(result)
            }
        }
    }
