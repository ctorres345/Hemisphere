package io.github.ctorres345.hemisphere.feature.browser.rename

import android.database.SQLException
import io.github.ctorres345.hemisphere.core.domain.files.CompressEntriesUseCase
import io.github.ctorres345.hemisphere.core.domain.files.CreateEntryResult
import io.github.ctorres345.hemisphere.core.domain.files.CreateEntryUseCase
import io.github.ctorres345.hemisphere.core.domain.files.RenameEntryResult
import io.github.ctorres345.hemisphere.core.domain.files.RenameEntryUseCase
import io.github.ctorres345.hemisphere.feature.browser.BrowserUiState
import io.github.ctorres345.hemisphere.feature.browser.compress.toNameResult
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneId
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneIntent
import io.github.ctorres345.hemisphere.feature.browser.pane.TabState
import io.github.ctorres345.hemisphere.feature.browser.selection.SelectionAction
import io.github.ctorres345.hemisphere.feature.browser.selection.actionTarget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.seconds

/**
 * The part of `BrowserViewModel` that runs the dialogs for a rename and for a new folder, file or zip. A new or closed dialog
 * cancels the last one's try, so an old answer never reaches another dialog.
 */
internal class NameDialogs(
    private val scope: CoroutineScope,
    private val renameEntry: RenameEntryUseCase,
    private val createEntry: CreateEntryUseCase,
    private val compressEntries: CompressEntriesUseCase,
    private val state: () -> BrowserUiState,
    private val emit: (NameResult) -> Unit,
    private val stopReveal: (PaneId, String) -> Unit,
) {
    private var submission: Job? = null
    private val revealTimeouts = mutableMapOf<PaneId, Job>()

    fun open(dialog: NameDialog) {
        submission?.cancel()
        emit(NameResult.Opened(dialog))
    }

    fun onIntent(intent: NameIntent) {
        when (intent) {
            is NameIntent.Edit -> {
                emit(NameResult.Edited(intent.name))
            }

            NameIntent.Confirm -> {
                confirm()
            }

            NameIntent.Dismiss -> {
                submission?.cancel()
                emit(NameResult.Closed)
            }
        }
    }

    private fun confirm() {
        val current = state()
        val dialog = current.naming ?: return
        if (dialog.submitting || current.nameProblem() != null) return
        emit(NameResult.Submitted)
        submission =
            scope.launch {
                val result = submit(dialog)
                emit(result)
                if (result is NameResult.Queued) stopRevealLater(dialog.pane, result.name)
            }
    }

    private fun stopRevealLater(
        pane: PaneId,
        name: String,
    ) {
        revealTimeouts.remove(pane)?.cancel()
        revealTimeouts[pane] =
            scope.launch {
                delay(REVEAL_WITHIN)
                stopReveal(pane, name)
            }
    }

    /** Queues the job. A full device cannot save it: the dialog says so, unless it was closed meanwhile. */
    private suspend fun submit(dialog: NameDialog): NameResult =
        try {
            queue(dialog)
        } catch (ignored: SQLException) {
            currentCoroutineContext().ensureActive()
            NameResult.Refused(NameProblem.NotSaved)
        }

    private suspend fun queue(dialog: NameDialog): NameResult {
        val name = dialog.finalName
        val entry = dialog.entry
        return when {
            entry != null -> renameEntry(dialog.folder.child(entry.name, entry.ref), name).toNameResult(name)
            dialog.packs.isEmpty() -> createEntry(dialog.folder, name, dialog.creates).toNameResult(name)
            else -> compressEntries(dialog.packs.map { it.path }, dialog.folder, name).toNameResult(name)
        }
    }
}

/** How long after its job is queued a row is still shown. After that the job failed or waits for an answer. */
internal val REVEAL_WITHIN = 5.seconds

/** The dialog [intent] asks for: to rename one row, or for a new entry. Null for a tap from a folder left since. */
internal fun TabState.nameDialogFor(
    pane: PaneId,
    intent: PaneIntent,
): NameDialog? =
    when (intent) {
        is PaneIntent.Act -> {
            val target = if (intent.action == SelectionAction.Rename) actionTarget(intent) else null
            target?.items?.singleOrNull()?.let { NameDialog(pane, it.folder, it.entry, openFolder = folder) }
        }

        is PaneIntent.NewEntry -> {
            NameDialog(pane, folder, entry = null, name = intent.suggestion, creates = intent.kind)
                .takeIf { intent.from == folder }
        }

        else -> {
            null
        }
    }

private fun CreateEntryResult.toNameResult(name: String): NameResult =
    when (this) {
        is CreateEntryResult.Queued -> NameResult.Queued(name)
        CreateEntryResult.InUse -> NameResult.Refused(NameProblem.InUse)
        is CreateEntryResult.Failed -> NameResult.Refused(error.asNameProblem())
    }

private fun RenameEntryResult.toNameResult(name: String): NameResult =
    when (this) {
        is RenameEntryResult.Queued -> NameResult.Queued(name)
        RenameEntryResult.Unchanged -> NameResult.Closed
        RenameEntryResult.InUse -> NameResult.Refused(NameProblem.InUse)
        is RenameEntryResult.Failed -> NameResult.Refused(error.asNameProblem())
    }
