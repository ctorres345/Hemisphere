package io.github.ctorres345.hemisphere.feature.editor

import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.TextDraft
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Keeps the draft of the text in [state] up to date, one step at a time. [onNotKept] says once that it cannot. */
internal class DraftKeeper(
    private val state: StateFlow<EditorUiState>,
    private val save: suspend (FsPath, TextDraft) -> Boolean,
    private val delete: suspend (FsPath) -> Unit,
    private val onNotKept: () -> Unit,
) {
    private val lock = Mutex()
    private var waiting: Job? = null
    private var hasFailed = false
    private var kept: TextDraft? = null

    /** The first change after a rest starts the wait, so typing on does not put the draft off. */
    fun keepSoon(scope: CoroutineScope) {
        if (waiting?.isActive == true) return
        waiting =
            scope.launch {
                val length =
                    state.value.document
                        ?.text
                        ?.length ?: 0
                delay(if (length > LONG_TEXT) LONG_DELAY_MS else DELAY_MS)
                // A change during the write below starts a wait of its own.
                waiting = null
                keep()
            }
    }

    /** Makes the draft say what the text does now, or takes it away when all of that is saved. */
    suspend fun keep() =
        locked {
            val current = state.value
            val document = current.document
            if (document == null || document.readOnly != null || current.closed) return@locked
            val draft = document.draft.takeIf { document.isDirty }
            if (draft != null && draft == kept) return@locked
            val isKept =
                if (draft != null) {
                    save(current.path, draft)
                } else {
                    delete(current.path)
                    true
                }
            kept = draft.takeIf { isKept }
            if (!isKept && !hasFailed) onNotKept()
            hasFailed = !isKept
        }

    /** Deletes the draft, then runs [after] before another can be kept. */
    suspend fun drop(after: () -> Unit = {}) =
        locked {
            delete(state.value.path)
            kept = null
            after()
        }

    private suspend fun locked(block: suspend () -> Unit) = withContext(NonCancellable) { lock.withLock { block() } }

    private companion object {
        const val DELAY_MS = 1_000L

        /** Each draft is written whole, so a long one less often. */
        const val LONG_DELAY_MS = 5_000L
        const val LONG_TEXT = 64 * 1024
    }
}
