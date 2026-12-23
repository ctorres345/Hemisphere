package io.github.ctorres345.hemisphere.core.designsystem

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier

/**
 * Shows [hostState]'s snackbars in the prototype's `.snack` style: the theme's text and canvas colors
 * swapped, flat, across the screen's width. Put it in a `Scaffold`'s `snackbarHost` slot, which keeps it
 * above the bottom bar. TalkBack reads each message as it shows. It draws the message only, no action.
 */
@Composable
fun HemisphereSnackbarHost(
    hostState: SnackbarHostState,
    modifier: Modifier = Modifier,
) {
    SnackbarHost(hostState = hostState, modifier = modifier) { data -> HemisphereSnackbar(data.visuals.message) }
}

/**
 * Shows [text] in place of the message showing. [onGone] runs when it is done, and also when the screen leaves
 * before that, so a message never shows again on return.
 */
suspend fun SnackbarHostState.showOnce(
    text: String,
    onGone: () -> Unit,
) {
    try {
        showSnackbar(text)
    } finally {
        onGone()
    }
}

/** One snackbar. `internal` for its goldens: [HemisphereSnackbarHost] fades it in and out. */
@Composable
internal fun HemisphereSnackbar(
    message: String,
    modifier: Modifier = Modifier,
) {
    val colors = HemisphereTheme.colors
    Surface(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(start = HemisphereSpacing.s, end = HemisphereSpacing.s, bottom = HemisphereSpacing.s),
        shape = HemisphereShapes.row,
        color = colors.textPrimary,
        contentColor = colors.surfaceCanvas,
    ) {
        Box(
            modifier =
                Modifier
                    .heightIn(min = HemisphereSizes.snackbar)
                    .padding(horizontal = HemisphereSpacing.l, vertical = HemisphereSpacing.s),
            contentAlignment = Alignment.CenterStart,
        ) {
            Text(message, style = HemisphereTheme.typography.body)
        }
    }
}
