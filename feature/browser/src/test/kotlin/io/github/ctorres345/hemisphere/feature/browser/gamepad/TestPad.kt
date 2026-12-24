package io.github.ctorres345.hemisphere.feature.browser.gamepad

import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.View
import androidx.activity.ComponentActivity
import io.github.ctorres345.hemisphere.core.designsystem.InputReporter
import io.github.ctorres345.hemisphere.core.input.GamepadAction
import io.github.ctorres345.hemisphere.core.input.GamepadActions
import io.github.ctorres345.hemisphere.core.input.GamepadInput
import io.github.ctorres345.hemisphere.core.input.GamepadWindow
import io.github.ctorres345.hemisphere.core.input.PopupWindow
import kotlinx.coroutines.test.TestScope

/** A gamepad wired to [activity] and its popups the way `MainActivity` does it. Use it on the main thread. */
internal class TestPad(
    private val activity: () -> ComponentActivity,
) {
    val actions = GamepadActions()

    /** Its ticks never come: a range starts with a direction instead. */
    private val input = GamepadInput(TestScope(), actions)

    private val window =
        object : GamepadWindow {
            override val view: View get() = activity().window.decorView
            override val takesActions = true

            override fun send(event: KeyEvent) {
                activity().dispatchKeyEvent(event)
            }

            override fun back() = activity().onBackPressedDispatcher.onBackPressed()
        }

    /** For the popups: a menu or a dialog has its own window. */
    val reporter =
        object : InputReporter {
            override fun onKey(
                event: KeyEvent,
                view: View,
            ) = input.onKey(event, PopupWindow(view))

            override fun onPointer() = Unit
        }

    fun down(keyCode: Int) = key(KeyEvent.ACTION_DOWN, keyCode)

    fun up(keyCode: Int) = key(KeyEvent.ACTION_UP, keyCode)

    fun cancel(keyCode: Int) = key(KeyEvent.ACTION_UP, keyCode, KeyEvent.FLAG_CANCELED)

    fun page(down: Boolean) = actions.dispatch(if (down) GamepadAction.PageDown else GamepadAction.PageUp)

    private fun key(
        action: Int,
        keyCode: Int,
        flags: Int = 0,
    ) {
        val now = SystemClock.uptimeMillis()
        val event = KeyEvent(now, now, action, keyCode, 0, 0, DEVICE, 0, flags, InputDevice.SOURCE_GAMEPAD)
        if (!input.onKey(event, window)) activity().dispatchKeyEvent(event)
    }

    private companion object {
        const val DEVICE = 1
    }
}
