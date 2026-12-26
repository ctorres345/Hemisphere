package io.github.ctorres345.hemisphere.feature.browser.selection

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput

/** Calls [onClick] on a secondary (right) mouse click, and keeps the click from the row. */
internal fun Modifier.secondaryClick(onClick: () -> Unit): Modifier =
    pointerInput(onClick) {
        awaitEachGesture {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (event.type == PointerEventType.Press && event.buttons.isSecondaryPressed) {
                event.changes.forEach { it.consume() }
                onClick()
            }
        }
    }

/** Opens a row's menu with a mouse's second button or a keyboard's Menu key. */
internal fun Modifier.opensMenu(onMenu: () -> Unit): Modifier =
    secondaryClick(onMenu).onPreviewKeyEvent { event ->
        val menuKey = event.key == Key.Menu && event.type == KeyEventType.KeyUp
        if (menuKey) onMenu()
        menuKey
    }
