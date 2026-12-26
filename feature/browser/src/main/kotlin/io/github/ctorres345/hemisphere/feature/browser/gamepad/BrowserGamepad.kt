package io.github.ctorres345.hemisphere.feature.browser.gamepad

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.ctorres345.hemisphere.core.input.GamepadAction
import io.github.ctorres345.hemisphere.core.input.OnGamepadAction
import io.github.ctorres345.hemisphere.feature.browser.BrowserIntent
import io.github.ctorres345.hemisphere.feature.browser.BrowserUiState
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneHandle
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneId
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneIntent
import io.github.ctorres345.hemisphere.feature.browser.tabs.prepare

/**
 * Does what the gamepad's buttons ask of the Browser ([commandFor]) while it is the screen in front.
 * [listsCovered] is true while Places, as the drawer or a tapped rail, lies over the rows.
 */
@Composable
internal fun BrowserGamepad(
    state: BrowserUiState,
    panes: Map<PaneId, PaneHandle>,
    listsCovered: Boolean,
    onIntent: (BrowserIntent) -> Unit,
) {
    val ltr = LocalLayoutDirection.current == LayoutDirection.Ltr
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    OnGamepadAction { action ->
        val inFront = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        val cursor = panes.getValue(state.shell.activePane).position.cursor
        val command = if (inFront) state.commandFor(action, cursor.row, ltr) else null
        if (action == GamepadAction.MarkRange) {
            // Only a range that starts on a row goes on: held on Places or the path, it marks no rows it enters.
            panes.values.forEach { it.position.cursor.ranging = command != null && it.position.cursor === cursor }
        }
        when (command) {
            is GamepadCommand.Send -> {
                if (!listsCovered || !command.intent.changesTabs) onIntent(command.intent.prepared(state, panes))
                (command.intent as? BrowserIntent.Activate)?.let { panes.getValue(it.pane).takeFocus() }
            }

            GamepadCommand.OpenRowMenu -> {
                cursor.openMenu?.invoke()
            }

            is GamepadCommand.Page -> {
                if (!listsCovered) cursor.page(command.down)
            }

            null -> {}
        }
        command != null
    }
}

private val BrowserIntent.changesTabs: Boolean get() = this is BrowserIntent.Pane && intent is PaneIntent.Tab

/** With where the user is, and the focus moved along when the tab changes ([prepare]). */
private fun BrowserIntent.prepared(
    state: BrowserUiState,
    panes: Map<PaneId, PaneHandle>,
): BrowserIntent =
    if (this is BrowserIntent.Pane) {
        copy(intent = panes.getValue(pane).prepare(state.panes[pane], intent))
    } else {
        this
    }

/** Without rows to go to, the pane itself takes the focus. */
private fun PaneHandle.takeFocus() {
    if (!position.cursor.focusRows()) focus.requestFocus()
}
