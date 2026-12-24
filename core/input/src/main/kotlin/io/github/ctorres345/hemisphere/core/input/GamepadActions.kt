package io.github.ctorres345.hemisphere.core.input

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Where the gamepad's buttons reach the screens. Each part of the UI adds a handler with [OnGamepadAction];
 * the newest one is asked first, and the first to return true takes the action. Main thread only.
 */
class GamepadActions {
    private val handlers = mutableListOf<(GamepadAction) -> Boolean>()

    /** True while Ⓨ is held after a [GamepadAction.MarkRange]: moving the focus now extends the range. */
    val isRangeHeld: Boolean get() = rangeHeld()

    /** Set by the [GamepadInput] that feeds this. */
    internal var rangeHeld: () -> Boolean = { false }

    /** Gives [action] to the handlers; false when none took it. */
    fun dispatch(action: GamepadAction): Boolean = handlers.asReversed().toList().any { it(action) }

    internal fun add(handler: (GamepadAction) -> Boolean) {
        handlers += handler
    }

    internal fun remove(handler: (GamepadAction) -> Boolean) {
        handlers -= handler
    }
}

/** The app's [GamepadActions], or null (previews, tests): then no button arrives. */
@Suppress("ComposeCompositionLocalUsage") // The Activity's input is app-wide.
val LocalGamepadActions = staticCompositionLocalOf<GamepadActions?> { null }

/** Handles gamepad actions while this is on screen. [handler] returns true for an action it took. */
@Composable
fun OnGamepadAction(handler: (GamepadAction) -> Boolean) {
    val actions = LocalGamepadActions.current ?: return
    val currentHandler by rememberUpdatedState(handler)
    DisposableEffect(actions) {
        val added: (GamepadAction) -> Boolean = { currentHandler(it) }
        actions.add(added)
        onDispose { actions.remove(added) }
    }
}
