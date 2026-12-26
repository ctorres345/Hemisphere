package io.github.ctorres345.hemisphere.feature.browser.pane

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusTarget
import io.github.ctorres345.hemisphere.core.designsystem.focusRing
import io.github.ctorres345.hemisphere.feature.browser.hasButton

/**
 * Lets the content take focus as a whole while it has no row to: in Dual when the folder is empty, so the
 * D-pad can reach the pane, in both layouts when it has an error without a button, and in both while the
 * folder loads, so focus stays in the pane. It holds the focus a frame longer, until the first rows
 * are there to take it, and from the moment a folder is [opening], as one that is read at once never shows as
 * loading. So too once the button is gone, as the folder is read, by itself or not: it had the focus. One focus target
 * for every case, as focus moves while the old rows are being taken away, too early for a new one.
 */
@Composable
internal fun Modifier.holdFocusWithoutRows(
    tab: TabState,
    dual: Boolean,
    opening: () -> Boolean,
): Modifier {
    val failed = tab.isDoneWithoutRows && tab.error != null
    val empty = (dual && tab.hasNoRows) || (failed && tab.error?.hasButton() == false)
    val noRows = empty || tab.isLoading
    var holding by remember { mutableStateOf(noRows) }
    var hadButton by remember { mutableStateOf(failed) }
    LaunchedEffect(noRows, failed) {
        if (!noRows) withFrameNanos {}
        holding = noRows
        hadButton = failed
    }
    return then(if (empty) Modifier.focusRing() else Modifier)
        .focusProperties { canFocus = noRows || holding || (hadButton && !failed) || opening() }
        .focusTarget()
}
