package io.github.ctorres345.hemisphere.feature.browser

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import io.github.ctorres345.hemisphere.core.designsystem.ButtonHintFooter
import io.github.ctorres345.hemisphere.core.designsystem.ButtonHints
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.LocalFaceButtonLayout
import io.github.ctorres345.hemisphere.core.designsystem.LocalInputMode
import io.github.ctorres345.hemisphere.core.model.PaneLayout
import io.github.ctorres345.hemisphere.feature.browser.clipboard.ClipboardIntent
import io.github.ctorres345.hemisphere.feature.browser.clipboard.ClipboardTray
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneIntent
import io.github.ctorres345.hemisphere.feature.browser.pane.TabState
import io.github.ctorres345.hemisphere.feature.browser.selection.SelectionActionBar
import io.github.ctorres345.hemisphere.feature.browser.selection.SelectionSummary
import io.github.ctorres345.hemisphere.feature.browser.selection.selecting

/**
 * What lies under the panes: Single's own bar, and below it on a gamepad the button hints, which then keep clear
 * of the navigation bar for both. Nothing in Dual without a gamepad.
 */
@Composable
internal fun BrowserBottomBar(
    state: BrowserUiState,
    tab: TabState,
    selection: SelectionSummary?,
    onPaneIntent: (PaneIntent) -> Unit,
    onIntent: (BrowserIntent) -> Unit,
) {
    val dual = state.shell.layout == PaneLayout.Dual
    val hasBar = !dual && (selection != null || state.shell.clipboard != null)
    val showsHints = LocalInputMode.current.showsHints
    // No empty Column: the Scaffold would take it for a bar that keeps clear of the navigation bar itself.
    if (!hasBar && !showsHints) return
    val hints =
        when {
            tab.selecting -> ButtonHints.Selection
            tab.isDoneWithoutRows -> ButtonHints.NoRows
            else -> ButtonHints.Rows
        }
    Column {
        if (hasBar) {
            val footerInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)
            Box(if (showsHints) Modifier.consumeWindowInsets(footerInsets) else Modifier) {
                SingleBottomBar(state, tab, selection, onPaneIntent, onIntent)
            }
        }
        ButtonHintFooter(
            layout = LocalFaceButtonLayout.current,
            hints = hints,
            dual = dual,
            modifier =
                Modifier
                    .background(HemisphereTheme.colors.surfaceRaised)
                    .windowInsetsPadding(
                        WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
                    ),
        )
    }
}

/** Single's bar under the list: the selection's actions, else the clipboard tray while something is on it. */
@Composable
private fun SingleBottomBar(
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
            fromName = clipboard.from?.let(state::nameOf),
            onPaste = onPaste.takeUnless { tab.lock.locked || tab.search != null },
            onClear = { onIntent(BrowserIntent.Clipboard(ClipboardIntent.Clear)) },
        )
    }
}
