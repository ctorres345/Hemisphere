package io.github.ctorres345.hemisphere.feature.crash

import android.app.Activity
import android.content.Intent
import android.view.KeyEvent.ACTION_DOWN
import android.view.KeyEvent.ACTION_UP
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyPress
import androidx.test.platform.app.InstrumentationRegistry
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.InputMode
import io.github.ctorres345.hemisphere.core.designsystem.LocalInputMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.ui.input.key.KeyEvent as ComposeKeyEvent

/** Reading, sharing and closing the report, by touch and with the D-pad on a short handheld screen. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w640dp-h360dp-land-xhdpi")
class CrashReportScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val intents = mutableListOf<CrashIntent>()

    private fun show(
        report: String? = CrashSamples.report,
        input: InputMode = InputMode.Gamepad,
    ) {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(input == InputMode.Touch)
        compose.setContent {
            CompositionLocalProvider(LocalInputMode provides input) {
                HemisphereTheme { CrashReportDialog(CrashUiState(report), intents::add) }
            }
        }
        compose.waitForIdle()
    }

    private fun press(code: Int) {
        listOf(ACTION_DOWN, ACTION_UP).forEach { action ->
            val event = ComposeKeyEvent(AndroidKeyEvent(action, code))
            compose.onAllNodes(isRoot()).onLast().performKeyPress(event)
            compose.waitForIdle()
        }
    }

    private val text: SemanticsNodeInteraction get() = compose.onNode(hasScrollAction())

    private fun scrolled() = text.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange]

    @Test
    fun `without a report nothing shows`() {
        show(report = null)
        compose.onNodeWithText("Hemisphere crashed last time").assertDoesNotExist()
    }

    @Test
    fun `the D-pad scrolls the whole report, then reaches both buttons`() {
        show()
        text.assertIsFocused()
        press(KEYCODE_DPAD_CENTER)
        assertEquals(emptyList<CrashIntent>(), intents)

        val range = scrolled()
        assertTrue(range.maxValue() > 0)
        var presses = 0
        while (range.value() < range.maxValue()) {
            press(KEYCODE_DPAD_DOWN)
            check(++presses < 100) { "stuck at ${range.value()} of ${range.maxValue()}" }
        }
        text.assertIsFocused()

        press(KEYCODE_DPAD_DOWN)
        press(KEYCODE_DPAD_LEFT)
        compose.onNodeWithText("Close").assertIsFocused()
        press(KEYCODE_DPAD_RIGHT)
        compose.onNodeWithText("Share report").assertIsFocused()
        press(KEYCODE_DPAD_UP)
        text.assertIsFocused()
        press(KEYCODE_DPAD_UP)
        assertTrue(range.value() < range.maxValue())
    }

    @Test
    fun `Share offers the apps that take text the same text the user read, and keeps the report`() {
        show(input = InputMode.Touch)
        compose.onNodeWithText("Share report").performClick()

        val activity: Activity = compose.activity
        val chooser = shadowOf(activity).nextStartedActivity
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        val send = checkNotNull(chooser.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java))
        assertEquals(Intent.ACTION_SEND, send.action)
        assertEquals("text/plain", send.type)
        assertEquals("Hemisphere crash report", send.getStringExtra(Intent.EXTRA_SUBJECT))
        assertEquals(CrashSamples.report, send.getStringExtra(Intent.EXTRA_TEXT))
        assertEquals(emptyList<CrashIntent>(), intents)
        compose.onNodeWithText(CrashSamples.report).assertExists()
    }

    @Test
    fun `Close closes it`() {
        show(input = InputMode.Touch)
        compose.onNodeWithText("Close").performClick()
        assertEquals(listOf<CrashIntent>(CrashIntent.Close), intents)
    }
}
