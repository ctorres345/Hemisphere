package io.github.ctorres345.hemisphere.feature.browser.gamepad

import io.github.ctorres345.hemisphere.core.input.GamepadAction
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.PaneLayout
import io.github.ctorres345.hemisphere.feature.browser.BrowserIntent
import io.github.ctorres345.hemisphere.feature.browser.BrowserUiState
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneId
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneIntent
import io.github.ctorres345.hemisphere.feature.browser.selection.isLocked

/**
 * What [action] does on this screen, or null when the Browser has nothing for it (design-system §3). [row] is
 * the focused row of the active pane, if the focus is on one, and [ltr] whether the left pane is drawn on the
 * left: L1 and R1 are physical sides.
 *
 * Ⓐ, Ⓑ and the directions are never handled here: they reach the focused control and system Back as keys. Start
 * belongs to the job queue, and L2 and R2 to tabs, which the MVP does not have.
 */
internal fun BrowserUiState.commandFor(
    action: GamepadAction,
    row: Entry?,
    ltr: Boolean,
): GamepadCommand? =
    when (action) {
        GamepadAction.Menu -> {
            row?.let(::menuFor)
        }

        GamepadAction.Mark -> {
            row?.let { onRow(PaneIntent.Mark(it, from = openTab.folder)) }
        }

        GamepadAction.MarkRange -> {
            row?.let { onRow(PaneIntent.LongPress(it, from = openTab.folder)) }
        }

        GamepadAction.PrevPane, GamepadAction.NextPane -> {
            activate(if ((action == GamepadAction.PrevPane) == ltr) PaneId.Left else PaneId.Right)
        }

        GamepadAction.PageUp, GamepadAction.PageDown -> {
            GamepadCommand.Page(down = action == GamepadAction.PageDown)
        }

        GamepadAction.Select -> {
            GamepadCommand.Send(BrowserIntent.ToggleLayout)
        }

        else -> {
            null
        }
    }

private val BrowserUiState.openTab get() = panes.getValue(shell.activePane).tab

/** A folder Android keeps private has no menu: marking it only says why (design-system §13). */
private fun BrowserUiState.menuFor(row: Entry): GamepadCommand =
    if (openTab.isLocked(row)) {
        onRow(PaneIntent.Mark(row, from = openTab.folder))
    } else {
        GamepadCommand.OpenRowMenu
    }

private fun BrowserUiState.onRow(intent: PaneIntent) = GamepadCommand.Send(BrowserIntent.Pane(shell.activePane, intent))

private fun BrowserUiState.activate(pane: PaneId): GamepadCommand? =
    if (shell.layout == PaneLayout.Dual) GamepadCommand.Send(BrowserIntent.Activate(pane)) else null
