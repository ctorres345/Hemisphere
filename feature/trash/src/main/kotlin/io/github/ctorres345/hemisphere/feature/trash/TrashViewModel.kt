package io.github.ctorres345.hemisphere.feature.trash

import android.database.sqlite.SQLiteException
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.ctorres345.hemisphere.core.domain.files.ObserveVolumesUseCase
import io.github.ctorres345.hemisphere.core.domain.trash.DeleteFromTrashResult
import io.github.ctorres345.hemisphere.core.domain.trash.DeleteFromTrashUseCase
import io.github.ctorres345.hemisphere.core.domain.trash.EmptyTrashResult
import io.github.ctorres345.hemisphere.core.domain.trash.EmptyTrashUseCase
import io.github.ctorres345.hemisphere.core.domain.trash.ObserveTrashUseCase
import io.github.ctorres345.hemisphere.core.domain.trash.RestoreFromTrashResult
import io.github.ctorres345.hemisphere.core.domain.trash.RestoreFromTrashUseCase
import io.github.ctorres345.hemisphere.core.mvi.MviViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Shows what is in Trash on the mounted volumes, and queues the jobs that restore or delete it. An item
 * leaves the screen when its job is done with it; the job queue shows how far it is.
 */
@HiltViewModel
class TrashViewModel
    @Inject
    constructor(
        observeTrash: ObserveTrashUseCase,
        observeVolumes: ObserveVolumesUseCase,
        private val restoreFromTrash: RestoreFromTrashUseCase,
        private val deleteFromTrash: DeleteFromTrashUseCase,
        private val emptyTrash: EmptyTrashUseCase,
    ) : MviViewModel<TrashUiState, TrashIntent, TrashResult>(TrashUiState(), ::reduce) {
        private var queueing: Job? = null

        init {
            viewModelScope.launch {
                combine(observeTrash(), observeVolumes(), TrashResult::Listed).conflate().collect(::emit)
            }
        }

        override fun onIntent(intent: TrashIntent) {
            when (intent) {
                is TrashIntent.Toggle -> emit(TrashResult.Toggled(intent.item.key))
                is TrashIntent.LongPress -> emit(TrashResult.LongPressed(intent.item.key))
                TrashIntent.SelectAll -> emit(TrashResult.SelectedAll)
                TrashIntent.ClearSelection -> emit(TrashResult.SelectionCleared)
                TrashIntent.Restore -> queue { restore() }
                TrashIntent.DeleteForever -> emit(TrashResult.ConfirmAsked(TrashConfirm.DeleteSelected))
                TrashIntent.EmptyTrash -> emit(TrashResult.ConfirmAsked(TrashConfirm.EmptyTrash))
                TrashIntent.Confirm -> confirmed()
                TrashIntent.Dismiss -> emit(TrashResult.ConfirmClosed)
                is TrashIntent.MessageShown -> emit(TrashResult.MessageCleared(intent.id))
            }
        }

        private fun confirmed() {
            val confirm = state.value.confirm ?: return
            emit(TrashResult.ConfirmClosed)
            queue {
                when (confirm) {
                    TrashConfirm.DeleteSelected -> deleteSelected()
                    TrashConfirm.EmptyTrash -> empty()
                }
            }
        }

        /** One at a time: a second press while the first job is being saved would find the items in use. */
        private fun queue(enqueue: suspend () -> TrashResult?) {
            if (queueing?.isActive == true) return
            queueing =
                viewModelScope.launch {
                    val result =
                        try {
                            enqueue()
                        } catch (_: SQLiteException) {
                            // The job was not saved (a full disk, say). The selection stays, to try again.
                            message(TrashMessage.Kind.Failed)
                        }
                    if (result != null) emit(result)
                }
        }

        private suspend fun restore(): TrashResult? =
            when (restoreFromTrash(state.value.selectedItems)) {
                is RestoreFromTrashResult.Queued -> TrashResult.SelectionCleared

                RestoreFromTrashResult.InUse -> message(TrashMessage.Kind.InUse)

                // The button is off for these; a press that was on its way does nothing.
                RestoreFromTrashResult.UnknownOrigin, RestoreFromTrashResult.NothingSelected -> null
            }

        private suspend fun deleteSelected(): TrashResult? =
            when (deleteFromTrash(state.value.selectedItems)) {
                is DeleteFromTrashResult.Queued -> TrashResult.SelectionCleared
                DeleteFromTrashResult.InUse -> message(TrashMessage.Kind.InUse)
                DeleteFromTrashResult.NothingSelected -> null
            }

        private suspend fun empty(): TrashResult? =
            when (val result = emptyTrash()) {
                is EmptyTrashResult.Queued -> {
                    when {
                        result.inUse.isEmpty() -> null
                        result.ids.isEmpty() -> message(TrashMessage.Kind.InUse)
                        else -> message(TrashMessage.Kind.SomeInUse)
                    }
                }

                EmptyTrashResult.AlreadyEmpty -> {
                    null
                }
            }

        private fun message(kind: TrashMessage.Kind) = TrashResult.MessageRaised(kind)
    }
