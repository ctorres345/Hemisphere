package io.github.ctorres345.hemisphere.feature.editor

import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type

internal fun Modifier.onDown(go: () -> Unit) = onArrow(Key.DirectionDown, go)

internal fun Modifier.onUp(go: () -> Unit) = onArrow(Key.DirectionUp, go)

/** Before the control that has the focus sees it: a text field takes every arrow for itself. */
private fun Modifier.onArrow(
    arrow: Key,
    go: () -> Unit,
) = onPreviewKeyEvent { event ->
    val isIt = event.key == arrow
    if (isIt && event.type == KeyEventType.KeyDown) go()
    isIt
}

/** What a keyboard's Ctrl does with S, Z, Y and F. */
internal fun onShortcut(
    event: KeyEvent,
    place: EditorPlace,
    onIntent: (EditorIntent) -> Unit,
): Boolean {
    val intent =
        when (event.key.takeIf { event.isCtrlPressed }) {
            Key.S -> EditorIntent.Save
            Key.Z -> if (event.isShiftPressed) EditorIntent.Redo else EditorIntent.Undo
            Key.Y -> EditorIntent.Redo
            Key.F -> EditorIntent.Find(FindIntent.Open(place.cursorStart))
            else -> null
        }
    if (intent != null && event.type == KeyEventType.KeyDown) onIntent(intent)
    return intent != null
}
