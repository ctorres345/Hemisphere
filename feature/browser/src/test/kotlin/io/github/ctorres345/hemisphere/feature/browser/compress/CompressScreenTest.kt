package io.github.ctorres345.hemisphere.feature.browser.compress

import android.view.KeyEvent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.requestFocus
import io.github.ctorres345.hemisphere.core.designsystem.InputMode
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobRequest
import io.github.ctorres345.hemisphere.feature.browser.gamepad.GamepadScreenFixture
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Compress in every menu that has it, and its name dialog, by touch and with a gamepad (HEM-136). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
// Robolectric needs Java 21 for API 35 and up; the build runs on JDK 17 (ADR 0003).
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-hdpi")
class CompressScreenTest : GamepadScreenFixture() {
    private val confirm = hasText("Compress") and hasClickAction() and hasAnyAncestor(isDialog())

    @Before
    fun addFiles() {
        provider.addFolder(home, *files("a.txt", "b.txt", "c.txt"))
    }

    private fun zipOf(
        vararg names: String,
        called: String,
    ) = JobRequest(JobKind.Compress, names.map(home::child), home, newName = called)

    @Test
    fun `a gamepad packs one file from the row's menu`() {
        show()
        row("a.txt").requestFocus()
        press(KeyEvent.KEYCODE_BUTTON_X)
        compose.onNodeWithText("Compress").requestFocus()
        pressInPopup(Key.ButtonA)

        compose.onNode(hasSetTextAction()).assertIsFocused()
        pressInPopup(Key.DirectionDown)
        compose.onNode(confirm).assertIsFocused()
        pressInPopup(Key.ButtonA)

        assertEquals(listOf(zipOf("a.txt", called = "a.zip")), jobs.enqueued)
        compose.onNodeWithText("Compressing to a.zip").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w411dp-h914dp-port-hdpi")
    fun `on a phone the selected files go into one zip, which ends the selection`() {
        mode = InputMode.Touch
        show()
        row("a.txt").requestFocus()
        press(KeyEvent.KEYCODE_BUTTON_Y)
        row("c.txt").requestFocus()
        press(KeyEvent.KEYCODE_BUTTON_Y)
        compose.onNodeWithText("More").performClick()
        compose.onNodeWithText("Compress").performClick()
        settle()
        compose.onNode(hasSetTextAction()).performTextReplacement("saves")
        compose.onNode(confirm).performClick()
        settle()

        assertEquals(listOf(zipOf("a.txt", "c.txt", called = "saves.zip")), jobs.enqueued)
        assertEquals(emptyList<String>(), selectedNames())
    }

    @Test
    fun `files in use by a job keep the dialog open and the files selected`() {
        show()
        row("a.txt").requestFocus()
        press(KeyEvent.KEYCODE_BUTTON_Y)
        compose.onNodeWithContentDescription("More").performClick()
        compose.onNodeWithText("Compress").performClick()
        settle()

        jobs.refuseNext = true
        compose.onNode(confirm).performClick()
        settle()

        compose.onNodeWithText("In use by a file task. Try again when it finishes.").assertIsDisplayed()
        assertEquals(listOf("a.txt"), selectedNames())
        assertEquals(emptyList<JobRequest>(), jobs.enqueued)
    }
}
