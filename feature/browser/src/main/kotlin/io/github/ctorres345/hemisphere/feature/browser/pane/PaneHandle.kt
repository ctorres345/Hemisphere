package io.github.ctorres345.hemisphere.feature.browser.pane

import androidx.compose.ui.focus.FocusRequester

/**
 * What the screen needs from a pane it draws, for a control outside the pane (Places): [focus] moves
 * focus into it, and [position] reads where the user is in its list, or is null while no list shows.
 * UI-only, so it is not in the state.
 */
internal class PaneHandle {
    val focus = FocusRequester()
    var position: (() -> ScrollAnchor)? = null
}
