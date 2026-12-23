package io.github.ctorres345.hemisphere.core.designsystem

import androidx.compose.foundation.focusGroup
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties

/**
 * Sends focus that comes to the screen from nowhere to [target]. When the focused row goes away, as when a
 * folder opens, Android focuses the control nearest the top left, such as the first breadcrumb or Back.
 */
fun Modifier.returnFocusTo(
    target: FocusRequester,
    enabled: Boolean = true,
) = focusProperties {
    onEnter = {
        // Android asks for Down; a request for one control is Enter, and Tab is Next or Previous.
        if (enabled && requestedFocusDirection == FocusDirection.Down) target.requestFocus()
    }
}.focusGroup()

/**
 * Sends Up from this content to [target]. The snackbar lies over the end of a list, so the search for what is
 * above its button passes the whole list over.
 */
fun Modifier.leavesUpTo(target: FocusRequester) =
    focusProperties {
        onExit = { if (requestedFocusDirection == FocusDirection.Up) target.requestFocus() }
    }.focusGroup()
