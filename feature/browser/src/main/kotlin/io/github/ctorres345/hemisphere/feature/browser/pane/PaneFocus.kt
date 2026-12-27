package io.github.ctorres345.hemisphere.feature.browser.pane

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusProperties
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusTarget
import io.github.ctorres345.hemisphere.core.designsystem.focusRing
import io.github.ctorres345.hemisphere.feature.browser.hasButton
import io.github.ctorres345.hemisphere.feature.browser.selection.offersNewFolder

/**
 * Lets the content take focus as a whole while it has no row to: in Dual when the folder is empty, so the
 * D-pad can reach the pane, in both layouts when it has an error without a button, and in both while the
 * folder loads, so focus stays in the pane. It holds the focus a frame longer, until the first rows
 * are there to take it, and from the moment a folder is [opening], as one that is read at once never shows as
 * loading. So too once the button is gone, as the folder is read or gets its first file: it had the focus. One
 * focus target for every case, as focus moves while the old rows are being taken away, too early for a new one.
 *
 * Only the D-pad goes to the [newFolder] button of an empty folder: nothing puts the focus on it by itself.
 */
@Composable
internal fun Modifier.holdFocusWithoutRows(
    tab: TabState,
    dual: Boolean,
    newFolder: FocusRequester,
    opening: () -> Boolean,
): Modifier {
    val failed = tab.isDoneWithoutRows && tab.error != null
    val empty = (dual && tab.hasNoRows) || (failed && tab.error?.hasButton() == false)
    val noRows = empty || tab.isLoading
    var holding by remember { mutableStateOf(noRows) }
    val mayHaveButton = failed || tab.offersNewFolder
    var hadButton by remember { mutableStateOf(mayHaveButton) }
    LaunchedEffect(noRows, mayHaveButton) {
        if (!noRows) withFrameNanos {}
        holding = noRows
        hadButton = mayHaveButton
    }
    return then(if (empty) Modifier.focusRing() else Modifier)
        .focusProperties {
            canFocus = noRows || holding || (hadButton && !mayHaveButton) || opening()
            if (tab.offersNewFolder) onlyDpadGoesTo(newFolder)
        }.focusTarget()
}

private fun FocusProperties.onlyDpadGoesTo(button: FocusRequester) {
    down = button
    onEnter = { if (requestedFocusDirection == FocusDirection.Enter) cancelFocusChange() }
}
