package io.github.ctorres345.hemisphere.feature.browser

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager

/** A text field keeps Up and Down for its cursor, which would trap a gamepad in it: with this they move the focus. */
@Composable
internal fun Modifier.leavesWithUpAndDown(): Modifier {
    val focusManager = LocalFocusManager.current
    return onPreviewKeyEvent { event ->
        val direction =
            when (event.key) {
                Key.DirectionDown -> FocusDirection.Down
                Key.DirectionUp -> FocusDirection.Up
                else -> null
            }
        if (direction != null && event.type == KeyEventType.KeyDown) focusManager.moveFocus(direction)
        direction != null
    }
}
