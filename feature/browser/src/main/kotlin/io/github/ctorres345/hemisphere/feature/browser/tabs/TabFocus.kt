package io.github.ctorres345.hemisphere.feature.browser.tabs

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.focus.FocusRequester
import io.github.ctorres345.hemisphere.feature.browser.BrowserIntent
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneHandle
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneId
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneIntent
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneState

/** The focus among the chips of a pane's tab row. */
internal class TabFocus {
    private val chips = mutableMapOf<Int, FocusRequester>()

    /** Whether the row has the focus: a tab, its close button or New tab. */
    var isInRow = false

    /** Moves the focus to the chip of the tab [id]. */
    fun chip(id: Int): FocusRequester = chips.getOrPut(id, ::FocusRequester)
}

/**
 * [intent] with where the user is in the rows, ready to send. When it shows another tab, the focus moves first, while
 * what has it is still there: from the rows to those of that tab, and from the tab row to its chip, or to its rows
 * when it has no chip yet or the row goes.
 */
internal fun PaneHandle.prepare(
    pane: PaneState?,
    intent: PaneIntent,
): PaneIntent {
    val ready = position.saveIn(intent)
    val after = pane?.tabResultFor(intent)?.let { reduceTabs(pane, it) }
    if (after == null || after.tab.id == pane.tab.id) return ready
    position.cursor.opening = after.tab.folder
    val hasChip = after.tabs.size in 2..pane.tabs.size
    when {
        tabs.isInRow && hasChip -> tabs.chip(after.tab.id).requestFocus()
        tabs.isInRow || position.cursor.contentFocused -> focus.requestFocus()
    }
    // A second press before the new tab is drawn asks for that one again, and not with this one's place for the next.
    val steps = ready is PaneIntent.Tab && ready.intent is TabIntent.Step
    return if (steps) ready.copy(intent = TabIntent.Show(after.tab.id)) else ready
}

/** Sends what the user does in the pane [id], shown by [handle], once it is ready ([prepare]). */
@Composable
internal fun rememberOnPaneIntent(
    id: PaneId,
    pane: PaneState?,
    handle: PaneHandle,
    onIntent: (BrowserIntent) -> Unit,
): (PaneIntent) -> Unit {
    val shown by rememberUpdatedState(pane)
    return remember(id, handle, onIntent) { { onIntent(BrowserIntent.Pane(id, handle.prepare(shown, it))) } }
}
