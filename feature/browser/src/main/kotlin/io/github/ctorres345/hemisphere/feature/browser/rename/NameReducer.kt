package io.github.ctorres345.hemisphere.feature.browser.rename

import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.feature.browser.BrowserMessage
import io.github.ctorres345.hemisphere.feature.browser.BrowserUiState
import io.github.ctorres345.hemisphere.feature.browser.pane.TabState
import io.github.ctorres345.hemisphere.feature.browser.selection.isLocked
import io.github.ctorres345.hemisphere.feature.browser.selection.keyOf
import io.github.ctorres345.hemisphere.feature.browser.selection.withoutStaleAnchor
import io.github.ctorres345.hemisphere.feature.browser.withMessage

/** Pure: no I/O, no coroutines, no clock. A result for a dialog that is closed changes nothing. */
internal fun reduceNaming(
    state: BrowserUiState,
    result: NameResult,
): BrowserUiState {
    val dialog = if (result is NameResult.Opened) result.dialog else state.naming ?: return state
    return when (result) {
        is NameResult.Opened -> state.withOpenedUnlessPrivate(dialog)
        is NameResult.Edited -> state.copy(naming = dialog.copy(name = result.name, refusal = null))
        NameResult.Submitted -> state.copy(naming = dialog.copy(submitting = true, refusal = null))
        is NameResult.Refused -> state.copy(naming = dialog.copy(submitting = false, refusal = result.problem))
        is NameResult.Queued -> state.withQueued(dialog.copy(name = result.name))
        NameResult.Closed -> state.copy(naming = null)
    }
}

/** This state without a dialog whose pane left its folder, such as one on a card that was pulled. */
internal fun BrowserUiState.withoutStaleNaming(): BrowserUiState {
    val dialog = naming ?: return this
    return if (panes[dialog.pane]?.tab?.folder == dialog.folder) this else copy(naming = null)
}

private fun BrowserUiState.withOpenedUnlessPrivate(dialog: NameDialog): BrowserUiState {
    val tab = panes[dialog.pane]?.tab ?: return this
    val locked = tab.lock.locked || dialog.entry?.let(tab::isLocked) == true
    return if (locked) withMessage(BrowserMessage.Kind.FolderIsPrivate) else copy(naming = dialog)
}

private fun BrowserUiState.withQueued(dialog: NameDialog): BrowserUiState {
    val pane = panes.getValue(dialog.pane)
    return copy(naming = null, panes = panes + (dialog.pane to pane.withTab(pane.tab.revealing(dialog))))
}

private fun TabState.revealing(dialog: NameDialog): TabState =
    (dialog.entry?.let(::withoutSelected) ?: this).copy(reveal = dialog.name)

private fun TabState.withoutSelected(entry: Entry): TabState =
    copy(selection = selection - keyOf(entry)).withoutStaleAnchor()
