package io.github.ctorres345.hemisphere.core.designsystem

import android.view.KeyEvent
import android.view.KeyEvent.ACTION_DOWN
import android.view.KeyEvent.ACTION_UP
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_ENTER
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyPress
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A press in the danger dialog counts only when it started there. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
// Robolectric needs Java 21 for API 35 and up; the build runs on JDK 17 (ADR 0003).
@Config(sdk = [34])
class DangerDialogTest {
    @get:Rule
    val compose = createComposeRule()

    private var confirmed = 0
    private var dismissed = 0

    @Before
    fun show() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        compose.setContent {
            CompositionLocalProvider(LocalInputMode provides InputMode.Gamepad) {
                HemisphereTheme {
                    val action = DangerAction("Delete", R.drawable.ic_selection_check) { confirmed++ }
                    DangerDialog("Delete forever?", "1 item", action, onDismiss = { dismissed++ })
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("Cancel").assertIsFocused()
    }

    private fun key(
        action: Int,
        code: Int,
        repeat: Int = 0,
    ) {
        val event =
            androidx.compose.ui.input.key
                .KeyEvent(KeyEvent(0, 0, action, code, repeat))
        compose.onAllNodes(isRoot()).onLast().performKeyPress(event)
        compose.waitForIdle()
    }

    private fun press(code: Int) {
        key(ACTION_DOWN, code)
        key(ACTION_UP, code)
    }

    @Test
    fun `a button held down since before the dialog opened presses nothing`() {
        key(ACTION_DOWN, KEYCODE_DPAD_CENTER, repeat = 7)
        key(ACTION_DOWN, KEYCODE_DPAD_CENTER, repeat = 8)
        key(ACTION_UP, KEYCODE_DPAD_CENTER)
        assertEquals(0 to 0, confirmed to dismissed)
    }

    @Test
    fun `not even once focus is on Delete, and a new press there counts`() {
        key(ACTION_DOWN, KEYCODE_ENTER, repeat = 3)
        press(KEYCODE_DPAD_RIGHT)
        compose.onNodeWithText("Delete").assertIsFocused()
        key(ACTION_DOWN, KEYCODE_ENTER, repeat = 4)
        key(ACTION_UP, KEYCODE_ENTER)
        assertEquals(0 to 0, confirmed to dismissed)

        press(KEYCODE_ENTER)
        assertEquals(1 to 0, confirmed to dismissed)
    }

    @Test
    fun `a press on Cancel closes it`() {
        press(KEYCODE_DPAD_CENTER)
        assertEquals(0 to 1, confirmed to dismissed)
    }
}
