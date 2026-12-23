package io.github.ctorres345.hemisphere.core.designsystem

import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.KeyInputModifierNode
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.InspectorInfo

/**
 * Keeps a press that started before this content showed from its buttons. A new window gets the repeats and the
 * release of a button still held down, and a repeat alone would count as a press on what has focus there.
 */
internal fun Modifier.ignoresHeldPress(): Modifier = this then IgnoresHeldPressElement

private data object IgnoresHeldPressElement : ModifierNodeElement<IgnoresHeldPressNode>() {
    override fun create() = IgnoresHeldPressNode()

    override fun update(node: IgnoresHeldPressNode) = Unit

    override fun InspectorInfo.inspectableProperties() {
        name = "ignoresHeldPress"
    }
}

private class IgnoresHeldPressNode :
    Modifier.Node(),
    KeyInputModifierNode {
    private val pressedHere = mutableSetOf<Key>()

    override fun onPreKeyEvent(event: KeyEvent): Boolean {
        if (event.key !in PRESS_KEYS) return false
        return when (event.type) {
            KeyEventType.KeyDown -> {
                if (event.nativeKeyEvent.repeatCount == 0) pressedHere += event.key
                event.key !in pressedHere
            }

            KeyEventType.KeyUp -> {
                !pressedHere.remove(event.key)
            }

            else -> {
                false
            }
        }
    }

    override fun onKeyEvent(event: KeyEvent): Boolean = false

    private companion object {
        /** The keys that press the focused button. Android turns a gamepad's Ⓐ into the D-pad's center. */
        val PRESS_KEYS = setOf(Key.DirectionCenter, Key.Enter, Key.NumPadEnter, Key.Spacebar, Key.ButtonA)
    }
}
