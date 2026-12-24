package io.github.ctorres345.hemisphere.feature.browser.delete

import android.database.SQLException
import io.github.ctorres345.hemisphere.core.domain.files.DeleteEntriesResult
import io.github.ctorres345.hemisphere.core.domain.files.DeleteEntriesUseCase
import io.github.ctorres345.hemisphere.core.domain.jobs.UndoLastResult
import io.github.ctorres345.hemisphere.core.domain.jobs.UndoLastUseCase
import io.github.ctorres345.hemisphere.core.model.JobId
import io.github.ctorres345.hemisphere.feature.browser.BrowserUiState
import io.github.ctorres345.hemisphere.feature.browser.selection.isLocked
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * The part of `BrowserViewModel` that runs Delete, Delete forever and Undo, one after the other. Only a
 * second press of Delete while the first is still being queued does nothing.
 */
internal class DeleteActions(
    private val scope: CoroutineScope,
    private val deleteEntries: DeleteEntriesUseCase,
    private val undoLast: UndoLastUseCase,
    private val state: () -> BrowserUiState,
    private val emit: (DeleteResult) -> Unit,
) {
    private val turn = Mutex()
    private var deleting: Job? = null

    /** Sends what [request] names to Trash, or asks first for a delete for good. */
    fun start(request: DeleteRequest) {
        val what = request.what
        val tab = state().panes.getValue(what.pane).tab
        when {
            what.entries.any(tab::isLocked) -> emit(DeleteResult.Refused(DeleteRefusal.Private))
            request.forever -> emit(DeleteResult.Asked(DeleteDialog(what)))
            deleting?.isActive != true -> deleting = run { delete(what, confirmed = false) }
        }
    }

    fun onIntent(intent: DeleteIntent) {
        when (intent) {
            DeleteIntent.Confirm -> {
                val dialog = state().deleting ?: return
                emit(DeleteResult.Closed)
                run { delete(dialog.what, confirmed = true) }
            }

            DeleteIntent.Dismiss -> {
                emit(DeleteResult.Closed)
            }

            is DeleteIntent.Undo -> {
                run(undoing = intent.job) { undo(intent.job) }
            }

            DeleteIntent.OpenTrash -> {
                // In turn: the message of a delete still being queued goes too.
                run { DeleteResult.TrashOpened }
            }
        }
    }

    /**
     * Not cancellable: what the user asked for must not be lost as the screen goes. The result is emitted before
     * the next one gets its turn, so results come in the order of the presses.
     */
    private fun run(
        undoing: JobId? = null,
        action: suspend () -> DeleteResult,
    ): Job =
        scope.launch {
            withContext(NonCancellable) {
                turn.withLock {
                    val result =
                        try {
                            action()
                        } catch (ignored: SQLException) {
                            DeleteResult.Refused(DeleteRefusal.NotSaved, undo = undoing)
                        }
                    emit(result)
                }
            }
        }

    private suspend fun delete(
        what: Deletion,
        confirmed: Boolean,
    ): DeleteResult =
        when (val result = deleteEntries(what.paths, confirmed)) {
            is DeleteEntriesResult.Queued -> {
                if (confirmed) DeleteResult.DeletedForever(what) else DeleteResult.Trashed(what, result.id)
            }

            is DeleteEntriesResult.NeedsConfirmation -> {
                DeleteResult.Asked(DeleteDialog(what, result.reason))
            }

            is DeleteEntriesResult.Failed -> {
                DeleteResult.Refused(DeleteRefusal.Unwritable(result.error))
            }

            DeleteEntriesResult.InUse -> {
                DeleteResult.Refused(DeleteRefusal.InUse)
            }

            DeleteEntriesResult.NothingSelected -> {
                DeleteResult.Closed
            }
        }

    private suspend fun undo(job: JobId): DeleteResult =
        when (undoLast(job)) {
            is UndoLastResult.Queued -> DeleteResult.UndoQueued
            UndoLastResult.InUse -> DeleteResult.Refused(DeleteRefusal.InUse, undo = job)
            UndoLastResult.NotOffered -> DeleteResult.Refused(DeleteRefusal.TooLate)
        }
}
