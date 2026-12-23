package io.github.ctorres345.hemisphere.feature.browser

import androidx.compose.runtime.Composable
import io.github.ctorres345.hemisphere.feature.browser.clipboard.ClipboardIntent
import io.github.ctorres345.hemisphere.feature.browser.clipboard.ClipboardTray
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneIntent
import io.github.ctorres345.hemisphere.feature.browser.pane.TabState
import io.github.ctorres345.hemisphere.feature.browser.selection.SelectionActionBar
import io.github.ctorres345.hemisphere.feature.browser.selection.SelectionSummary

/** Single's bar under the list: the selection's actions, else the clipboard tray while something is on it. */
@Composable
internal fun SingleBottomBar(
    state: BrowserUiState,
    tab: TabState,
    selection: SelectionSummary?,
    onPaneIntent: (PaneIntent) -> Unit,
    onIntent: (BrowserIntent) -> Unit,
) {
    val clipboard = state.shell.clipboard
    if (selection != null) {
        SelectionActionBar(selection, tab.folder, onPaneIntent)
    } else if (clipboard != null) {
        val folder = tab.folder
        val onPaste = { onIntent(BrowserIntent.Clipboard(ClipboardIntent.Paste(into = folder))) }
        ClipboardTray(
            clipboard = clipboard,
            fromName = state.nameOf(clipboard.from),
            onPaste = onPaste.takeUnless { tab.lock.locked },
            onClear = { onIntent(BrowserIntent.Clipboard(ClipboardIntent.Clear)) },
        )
    }
}
