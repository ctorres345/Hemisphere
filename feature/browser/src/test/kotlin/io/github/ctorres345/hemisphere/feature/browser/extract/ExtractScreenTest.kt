package io.github.ctorres345.hemisphere.feature.browser.extract

import android.database.SQLException
import android.view.KeyEvent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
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

/** Extract in every menu that has it, by touch and with a gamepad (HEM-130). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
// Robolectric needs Java 21 for API 35 and up; the build runs on JDK 17 (ADR 0003).
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-hdpi")
class ExtractScreenTest : GamepadScreenFixture() {
    private val request = JobRequest(JobKind.Extract, listOf(home.child("game.zip")), home, newName = "game")

    @Before
    fun addArchive() {
        provider.addFolder(home, *files("a.txt", "game.zip", "other.ZIP"))
    }

    @Test
    fun `a gamepad extracts from the row's menu`() {
        show()
        row("game.zip").requestFocus()
        press(KeyEvent.KEYCODE_BUTTON_X)
        compose.onNodeWithText("Extract").requestFocus()
        pressInPopup(Key.ButtonA)

        assertEquals(listOf(request), jobs.enqueued)
        compose.onNodeWithText("Extracting to game").assertIsDisplayed()
    }

    @Test
    fun `only an archive's row offers it`() {
        show()
        row("a.txt").requestFocus()
        press(KeyEvent.KEYCODE_BUTTON_X)

        compose.onNodeWithText("Rename").assertIsDisplayed()
        compose.onNodeWithText("Extract").assertDoesNotExist()
    }

    @Test
    fun `in Dual the selection's menu offers it for one archive, not for two`() {
        show()
        row("game.zip").requestFocus()
        press(KeyEvent.KEYCODE_BUTTON_Y)
        compose.onNodeWithContentDescription("More").performClick()
        compose.onNodeWithText("Extract").assertIsDisplayed()
        pressInPopup(Key.ButtonB)

        row("other.ZIP").requestFocus()
        press(KeyEvent.KEYCODE_BUTTON_Y)
        compose.onNodeWithContentDescription("More").performClick()
        compose.onNodeWithText("Delete forever").assertIsDisplayed()
        compose.onNodeWithText("Extract").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "w411dp-h914dp-port-hdpi")
    fun `on a phone the action bar has it under More, and it ends the selection`() {
        mode = InputMode.Touch
        show()
        row("game.zip").requestFocus()
        press(KeyEvent.KEYCODE_BUTTON_Y)
        compose.onNodeWithText("More").performClick()
        compose.onNodeWithText("Extract").performClick()
        settle()

        assertEquals(listOf(request), jobs.enqueued)
        assertEquals(emptyList<String>(), selectedNames())
    }

    @Test
    fun `an archive in use, or a job that cannot be saved, says so and stays selected`() {
        show()
        row("game.zip").requestFocus()
        press(KeyEvent.KEYCODE_BUTTON_Y)

        jobs.refuseNext = true
        extractSelection()
        compose.onNodeWithText("In use by a file task. Try again when it finishes.").assertIsDisplayed()

        jobs.failNext = SQLException("disk full")
        extractSelection()
        assertEquals(emptyList<JobRequest>(), jobs.enqueued)
        assertEquals(listOf("game.zip"), selectedNames())
    }

    private fun extractSelection() {
        compose.onNodeWithContentDescription("More").performClick()
        compose.onNodeWithText("Extract").performClick()
        settle()
    }
}
