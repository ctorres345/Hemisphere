package io.github.ctorres345.hemisphere.feature.browser.pane

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import io.github.ctorres345.hemisphere.feature.browser.ListPosition

/**
 * What the screen needs from a pane it draws, for a control outside the pane (Places). [focus] moves focus to its rows
 * and [searchField] to the text of its search; [focusWhenListed] asks for that once the open folder has them.
 * [position] is where the user is in the list, and [tabs] the focus in the tab row. UI-only, so it is not in the state.
 */
internal class PaneHandle {
    val focus = FocusRequester()
    val searchField = FocusRequester()
    var focusWhenListed by mutableStateOf(false)
    val position = ListPosition()
    val tabs get() = position.tabs

    /**
     * Takes the focus that a control gave up by leaving the screen, as the selection's Copy button does: first
     * anywhere in the pane, as it must have a place at once, then on the row that had it last.
     */
    fun takeBackFocus() {
        val row = position.cursor.lastInView()
        focus.requestFocus()
        if (row != null) position.cursor.returnTo(row)
    }
}
