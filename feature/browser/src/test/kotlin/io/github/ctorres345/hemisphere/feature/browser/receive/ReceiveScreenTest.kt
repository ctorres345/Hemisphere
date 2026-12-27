package io.github.ctorres345.hemisphere.feature.browser.receive

import android.database.SQLException
import android.view.KeyEvent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.requestFocus
import io.github.ctorres345.hemisphere.core.designsystem.InputMode
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.feature.browser.BrowserIntent
import io.github.ctorres345.hemisphere.feature.browser.gamepad.GamepadScreenFixture
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneId
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneIntent
import io.github.ctorres345.hemisphere.feature.browser.search.SearchIntent
import kotlinx.coroutines.Job
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Files from another app wait on the tray until the user picks a folder, by touch or with a gamepad (HEM-138). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
// Robolectric needs Java 21 for API 35 and up; the build runs on JDK 17 (ADR 0003).
@Config(sdk = [34], qualifiers = "w411dp-h914dp-port-hdpi")
class ReceiveScreenTest : GamepadScreenFixture() {
    private val ends = mutableListOf<ReceivedEnd>()

    @Before
    fun sendFiles() {
        sent.send("content://a/1", "photo.jpg", size = 2_000)
        sent.send("content://a/2", "notes.txt", size = 1_000)
        arrive("content://a/1", "content://a/2")
    }

    /** As the app does, which forgets what it was sent once that ended. */
    private fun arrive(vararg uris: String) {
        arriving =
            SentFiles(uris.toList()) {
                ends += it
                arriving = null
            }
    }

    private fun openMusic() {
        row("Music").requestFocus()
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(music, viewModel.tab.folder)
    }

    private fun saved(): Pair<FsPath?, List<String>> = jobs.enqueued.single().run { destination to createdNames }

    @Test
    fun `a gamepad opens a folder and saves there`() {
        show()
        compose.onNodeWithText("2 files to save").assertIsDisplayed()
        openMusic()
        row("song.mp3").requestFocus()
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNodeWithText("Save here").assertIsFocused()
        press(KeyEvent.KEYCODE_BUTTON_A)

        assertEquals(JobKind.Receive, jobs.enqueued.single().kind)
        assertEquals(music to listOf("photo.jpg", "notes.txt"), saved())
        assertEquals(listOf(ReceivedEnd.Done), ends)
        compose.onNodeWithText("Saving 2 files to Music").assertIsDisplayed()
        compose.onNodeWithText("Save here").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "w960dp-h540dp-land-hdpi")
    fun `in Dual the files go into the active pane's folder`() {
        show()
        openMusic()
        compose.onNodeWithText("Save here").performClick()
        settle()

        assertEquals(music, saved().first)
    }

    @Test
    fun `Cancel saves nothing and goes back to the other app`() {
        mode = InputMode.Touch
        show()
        compose.onNodeWithContentDescription("Cancel, save nothing").performClick()
        settle()

        assertEquals(listOf(ReceivedEnd.Cancelled), ends)
        assertEquals(0, jobs.enqueued.size)
        assertNull(viewModel.state.value.received)
    }

    @Test
    fun `Back goes up first, and at the root saves nothing and goes back to the other app`() {
        show()
        openMusic()
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        settle()
        assertEquals(home, viewModel.tab.folder)
        assertEquals(emptyList<ReceivedEnd>(), ends)

        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        settle()
        assertEquals(listOf(ReceivedEnd.Cancelled), ends)
        assertEquals(0, jobs.enqueued.size)
    }

    @Test
    fun `nothing can be saved into a search, which Back closes first`() {
        show()
        viewModel.onIntent(BrowserIntent.Pane(PaneId.Left, PaneIntent.Search(SearchIntent.Open(from = home))))
        settle()
        compose.onNodeWithText("2 files to save").assertIsDisplayed()
        compose.onNodeWithText("Save here").assertDoesNotExist()

        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        settle()

        compose.onNodeWithText("Save here").assertIsDisplayed()
        assertEquals(emptyList<ReceivedEnd>(), ends)
    }

    @Test
    fun `an app that is slow to name its files can be waited for or left`() {
        val answering = Job()
        sent.answering = answering
        show()
        compose.onNodeWithText("2 files to save").assertIsDisplayed()
        compose.onNodeWithText("Save here").performClick()
        settle()
        assertEquals(0, jobs.enqueued.size)

        answering.complete()
        settle()
        assertEquals(home, saved().first)
    }

    @Test
    fun `files that one job cannot hold are refused`() {
        val long = "content://a/" + "x".repeat(1_100_000)
        sent.send(long, "a.jpg")
        arrive(long)
        show()

        compose.onNodeWithText("Save here").performClick()
        settle()

        compose.onNodeWithText("These are too many files to save at once. Share fewer of them.").assertIsDisplayed()
        assertEquals(0, jobs.enqueued.size)
    }

    @Test
    fun `a job that cannot be queued says why, and the files still wait`() {
        show()
        jobs.refuseNext = true
        compose.onNodeWithText("Save here").performClick()
        settle()
        compose.onNodeWithText("In use by a file task. Try again when it finishes.").assertIsDisplayed()

        jobs.failNext = SQLException("disk full")
        compose.onNodeWithText("Save here").performClick()
        settle()
        compose.onNodeWithText("2 files to save").assertIsDisplayed()
        assertEquals(emptyList<ReceivedEnd>(), ends)
    }

    @Test
    fun `with nothing that can be saved the screen says so and shows no tray`() {
        arrive("file:///sdcard/a")
        show()

        compose.onNodeWithText("There is no file in this that Hemisphere can save.").assertIsDisplayed()
        compose.onNodeWithText("Save here").assertDoesNotExist()
        assertEquals(listOf(ReceivedEnd.Done), ends)
    }

    @Test
    fun `a single file shows its name and size`() {
        arrive("content://a/1")
        show()

        compose.onNodeWithText("photo.jpg", substring = true).assertIsDisplayed()
        compose.onNodeWithText("1 file to save").assertIsDisplayed()
    }

    @Test
    fun `the end of earlier files is not taken for the end of newer ones`() {
        val earlier = Received(listOf("content://a/1"), end = ReceivedEnd.Done)
        arrive("content://a/2")

        compose.setContent { ReceiveFiles(earlier, arriving) {} }

        compose.waitForIdle()
        assertEquals(emptyList<ReceivedEnd>(), ends)
    }
}
