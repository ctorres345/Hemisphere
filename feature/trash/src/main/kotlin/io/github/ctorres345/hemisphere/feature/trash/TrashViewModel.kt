package io.github.ctorres345.hemisphere.feature.trash

import android.database.sqlite.SQLiteException
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.ctorres345.hemisphere.core.domain.files.ObserveVolumesUseCase
import io.github.ctorres345.hemisphere.core.domain.settings.ObserveSettingsUseCase
import io.github.ctorres345.hemisphere.core.domain.trash.DeleteFromTrashResult
import io.github.ctorres345.hemisphere.core.domain.trash.DeleteFromTrashUseCase
import io.github.ctorres345.hemisphere.core.domain.trash.EmptyTrashResult
import io.github.ctorres345.hemisphere.core.domain.trash.EmptyTrashUseCase
import io.github.ctorres345.hemisphere.core.domain.trash.ObserveTrashUseCase
import io.github.ctorres345.hemisphere.core.domain.trash.RestoreFromTrashResult
import io.github.ctorres345.hemisphere.core.domain.trash.RestoreFromTrashUseCase
import io.github.ctorres345.hemisphere.core.model.TrashItem
import io.github.ctorres345.hemisphere.core.mvi.MviViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
        observeSettings: ObserveSettingsUseCase,
        private val restoreFromTrash: RestoreFromTrashUseCase,
        private val deleteFromTrash: DeleteFromTrashUseCase,
        private val emptyTrash: EmptyTrashUseCase,
    ) : MviViewModel<TrashUiState, TrashIntent, TrashResult>(TrashUiState(), ::reduce) {
        private var queueing: Job? = null

        init {
            viewModelScope.launch {
                combine(observeTrash(), observeVolumes(settled = true), TrashResult::Listed).conflate().collect(::emit)
            }
            viewModelScope.launch {
                observeSettings().collect { emit(TrashResult.SettingsLoaded(it)) }
            }
        }

        override fun onIntent(intent: TrashIntent) {
            when (intent) {
                is TrashIntent.Toggle -> emit(TrashResult.Toggled(intent.item.key))
                is TrashIntent.LongPress -> emit(TrashResult.LongPressed(intent.item.key))
                TrashIntent.SelectAll -> emit(TrashResult.SelectedAll)
                TrashIntent.ClearSelection -> emit(TrashResult.SelectionCleared)
                TrashIntent.Restore -> state.value.selectedItems.let { queue { restore(it) } }
                TrashIntent.DeleteForever -> emit(TrashResult.DeleteAsked)
                TrashIntent.EmptyTrash -> emit(TrashResult.EmptyAsked)
                TrashIntent.Confirm -> confirmed()
                TrashIntent.Dismiss -> emit(TrashResult.ConfirmClosed)
                is TrashIntent.MessageShown -> emit(TrashResult.MessageCleared(intent.id))
            }
        }

        private fun confirmed() {
            val confirm = state.value.confirm ?: return
            val items = state.value.confirmItems
            val queued =
                queue {
                    when (confirm) {
                        TrashConfirm.DeleteSelected -> delete(items)
                        is TrashConfirm.EmptyTrash -> empty(items)
                    }
                }
            if (queued) emit(TrashResult.ConfirmClosed)
        }

        /**
         * One at a time: a second press while the first job is being saved would find the items in use. False
         * when [enqueue] was refused for that reason; the dialog then stays open to press again. A job that
         * was accepted here is saved even if the user leaves the screen meanwhile.
         */
        private fun queue(enqueue: suspend () -> TrashResult?): Boolean {
            if (queueing?.isActive == true) return false
            queueing =
                viewModelScope.launch {
                    val result =
                        try {
                            withContext(NonCancellable) { enqueue() }
                        } catch (_: SQLiteException) {
                            message(TrashMessage.Kind.NotSaved)
                        }
                    if (result != null) emit(result)
                }
            return true
        }

        private suspend fun restore(items: List<TrashItem>): TrashResult? =
            when (restoreFromTrash(items)) {
                is RestoreFromTrashResult.Queued -> queued(items)
                RestoreFromTrashResult.InUse -> message(TrashMessage.Kind.InUse)
                RestoreFromTrashResult.UnknownOrigin, RestoreFromTrashResult.NothingSelected -> null
            }

        private suspend fun delete(items: List<TrashItem>): TrashResult? =
            when (deleteFromTrash(items)) {
                is DeleteFromTrashResult.Queued -> queued(items)
                DeleteFromTrashResult.InUse -> message(TrashMessage.Kind.InUse)
                DeleteFromTrashResult.NothingSelected -> null
            }

        private suspend fun empty(items: List<TrashItem>): TrashResult? =
            when (val result = emptyTrash(items)) {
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

        private fun queued(items: List<TrashItem>) = TrashResult.SelectionQueued(items.mapTo(HashSet()) { it.key })

        private fun message(kind: TrashMessage.Kind) = TrashResult.MessageRaised(kind)
    }
