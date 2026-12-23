package io.github.ctorres345.hemisphere.feature.browser.pane

import androidx.compose.foundation.focusGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusTarget
import io.github.ctorres345.hemisphere.core.designsystem.focusRing

/**
 * Sends focus that comes to the screen from nowhere to [target]. When the focused row goes away, as when a
 * folder opens, Android focuses the control nearest the top left: in Dual that is the left pane's first
 * breadcrumb, and focus there would make the left pane active.
 */
internal fun Modifier.returnFocusTo(
    target: FocusRequester,
    enabled: Boolean,
) = focusProperties {
    onEnter = {
        // Android asks for Down; a request for one control is Enter, and Tab is Next or Previous.
        if (enabled && requestedFocusDirection == FocusDirection.Down) target.requestFocus()
    }
}.focusGroup()

/**
 * Lets the content take focus as a whole while it has no row to: in Dual when the folder is empty, so the
 * D-pad can reach the pane, and in both layouts while the folder loads, so focus stays in the pane. It holds
 * the focus a frame longer, until the first rows are there to take it. One focus target for every case, as
 * focus moves while the old rows are being taken away, too early for a new one.
 */
@Composable
internal fun Modifier.holdFocusWithoutRows(
    tab: TabState,
    dual: Boolean,
): Modifier {
    val empty = dual && tab.hasNoRows
    val noRows = empty || tab.isLoading
    var holding by remember { mutableStateOf(noRows) }
    LaunchedEffect(noRows) {
        if (!noRows) withFrameNanos {}
        holding = noRows
    }
    return then(if (empty) Modifier.focusRing() else Modifier)
        .focusProperties { canFocus = noRows || holding }
        .focusTarget()
}
