package io.github.ctorres345.hemisphere.feature.browser.pane

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester

/**
 * What the screen needs from a pane it draws, for a control outside the pane (Places). [focus] moves
 * focus to its rows; [focusWhenListed] asks for that once the open folder has them. [position] reads
 * where the user is in the list, or is null while no list shows. UI-only, so it is not in the state.
 */
internal class PaneHandle {
    val focus = FocusRequester()
    var focusWhenListed by mutableStateOf(false)
    var position: (() -> ScrollAnchor)? = null
}
