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
import io.github.ctorres345.hemisphere.feature.browser.receive.ReceiveIntent
import io.github.ctorres345.hemisphere.feature.browser.receive.ReceiveTray
import io.github.ctorres345.hemisphere.feature.browser.receive.waitingFiles
import io.github.ctorres345.hemisphere.feature.browser.selection.SelectionActionBar
import io.github.ctorres345.hemisphere.feature.browser.selection.SelectionSummary
import io.github.ctorres345.hemisphere.feature.browser.selection.isReadOnly
import io.github.ctorres345.hemisphere.feature.browser.selection.selecting

/**
 * What lies under the panes: Single's own bar, or in both layouts the files that wait for a folder, and below it on a
 * gamepad the button hints, which then keep clear of the navigation bar for both.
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
    val received = state.waitingFiles
    val hasBar = received != null || (!dual && (selection != null || state.shell.clipboard != null))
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
                ListBottomBar(state, tab, selection, onPaneIntent, onIntent)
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

/**
 * The bar under the list: Single's selection actions, else the files from another app, which go into the active pane's
 * folder, else Single's clipboard tray while something is on it.
 */
@Composable
private fun ListBottomBar(
    state: BrowserUiState,
    tab: TabState,
    selection: SelectionSummary?,
    onPaneIntent: (PaneIntent) -> Unit,
    onIntent: (BrowserIntent) -> Unit,
) {
    val folder = tab.folder
    val clipboard = state.shell.clipboard
    val received = state.waitingFiles
    if (selection != null) {
        SelectionActionBar(selection, folder, onPaneIntent)
    } else if (received != null) {
        val onSave = { onIntent(BrowserIntent.Receive(ReceiveIntent.Save(into = folder))) }
        ReceiveTray(
            received = received,
            onSave = onSave.takeUnless { tab.takesNothing },
            onCancel = { onIntent(BrowserIntent.Receive(ReceiveIntent.Cancel)) },
        )
    } else if (clipboard != null) {
        val onPaste = { onIntent(BrowserIntent.Clipboard(ClipboardIntent.Paste(into = folder))) }
        ClipboardTray(
            clipboard = clipboard,
            fromName = clipboard.from?.let(state::nameOf),
            onPaste = onPaste.takeUnless { tab.takesNothing },
            onClear = { onIntent(BrowserIntent.Clipboard(ClipboardIntent.Clear)) },
        )
    }
}

/** Whether nothing can be put where this tab is: a private folder, a search, or the inside of an archive. */
private val TabState.takesNothing: Boolean get() = lock.locked || search != null || isReadOnly
