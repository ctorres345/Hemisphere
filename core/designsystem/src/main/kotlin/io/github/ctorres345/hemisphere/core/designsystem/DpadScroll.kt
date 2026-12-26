package io.github.ctorres345.hemisphere.core.designsystem

import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import kotlinx.coroutines.launch

/** How much of the text in view one D-pad press scrolls, so some lines stay to read on from. */
private const val PAGE_FRACTION = 0.6f

/**
 * For a long text with nothing in it to press: Up and Down scroll it as one block until it ends. Past the end the
 * press moves focus, as to a button beside it. Put it before `focusable`. [viewport] is the height in view, in pixels.
 */
@Composable
fun Modifier.scrollsWithDpad(
    state: ScrollableState,
    viewport: () -> Int,
): Modifier {
    val scope = rememberCoroutineScope()
    return onKeyEvent { event ->
        val direction =
            when (event.key) {
                Key.DirectionDown -> if (state.canScrollForward) 1 else 0
                Key.DirectionUp -> if (state.canScrollBackward) -1 else 0
                else -> 0
            }
        if (direction != 0 && event.type == KeyEventType.KeyDown) {
            scope.launch { state.animateScrollBy(direction * PAGE_FRACTION * viewport()) }
        }
        direction != 0
    }
}
