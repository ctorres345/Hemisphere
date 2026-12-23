package io.github.ctorres345.hemisphere.feature.browser.clipboard

import io.github.ctorres345.hemisphere.feature.browser.BrowserUiState
import io.github.ctorres345.hemisphere.feature.browser.layout.PaneLayout
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneId
import io.github.ctorres345.hemisphere.feature.browser.selection.isLocked
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * The part of `BrowserViewModel` that runs Copy, Move and the clipboard tray. One paste, or one copy to the
 * other pane, is queued at a time: a second press while the first is still being checked does nothing.
 */
internal class ClipboardActions(
    private val scope: CoroutineScope,
    private val sender: ClipboardSender,
    private val state: () -> BrowserUiState,
    private val emit: (ClipboardResult) -> Unit,
) {
    private var sending: Job? = null

    /** Puts [chosen], rows of [pane], on the tray in Single; in Dual sends them to the other pane's folder. */
    fun start(
        pane: PaneId,
        chosen: Clipboard,
    ) {
        val current = state()
        val tab = current.panes.getValue(pane).tab
        when {
            chosen.entries.any(tab::isLocked) -> {
                emit(ClipboardResult.Refused(chosen, ClipboardRefusal.Private))
            }

            current.shell.layout == PaneLayout.Single -> {
                emit(ClipboardResult.Filled(pane, chosen))
            }

            else -> {
                val other = PaneId.entries.first { it != pane }
                val into =
                    current.panes
                        .getValue(other)
                        .tab.folder
                send { sender.send(chosen, into, pane) }
            }
        }
    }

    fun onIntent(intent: ClipboardIntent) {
        when (intent) {
            is ClipboardIntent.Paste -> {
                val clipboard = state().shell.clipboard ?: return
                if (state().activePane?.tab?.folder == intent.into) send { sender.paste(clipboard, intent.into) }
            }

            ClipboardIntent.Clear -> {
                sending?.cancel()
                emit(ClipboardResult.Cleared)
            }
        }
    }

    private fun send(result: suspend () -> ClipboardResult) {
        if (sending?.isActive == true) return
        sending = scope.launch { emit(result()) }
    }
}
