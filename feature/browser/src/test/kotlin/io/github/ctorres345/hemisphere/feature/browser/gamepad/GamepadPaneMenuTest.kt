package io.github.ctorres345.hemisphere.feature.browser.gamepad

import android.view.KeyEvent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.requestFocus
import io.github.ctorres345.hemisphere.core.fs.testing.file
import io.github.ctorres345.hemisphere.core.model.FolderSort
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobRequest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Hidden files, sort by type and a new file, each with a gamepad alone. */
@RunWith(RobolectricTestRunner::class)
// Robolectric needs Java 21 for API 35 and up; the build runs on JDK 17 (ADR 0003).
@Config(sdk = [34], qualifiers = "w411dp-h914dp-port-hdpi")
class GamepadPaneMenuTest : GamepadScreenFixture() {
    private fun openMenu(button: String) {
        compose.onNodeWithContentDescription(button).requestFocus()
        press(KeyEvent.KEYCODE_BUTTON_A)
    }

    private fun item(text: String) = compose.onNode(hasText(text) and hasClickAction())

    /** Goes down in the open menu to [text], [steps] items below the first, which has the focus, and chooses it. */
    private fun choose(
        text: String,
        steps: Int,
    ) {
        repeat(steps) { pressInPopup(Key.DirectionDown) }
        item(text).assertIsFocused()
        pressInPopup(Key.ButtonA)
    }

    @Test
    fun `hidden files are shown and hidden again from the More menu`() {
        provider.addFolder(home, file(".env", size = 1), *files("a.txt"))
        show()
        compose.onNodeWithText(".env").assertDoesNotExist()

        openMenu("More actions")
        item("Show hidden files").assertIsOff()
        choose("Show hidden files", steps = 2)
        settle()
        row(".env").assertIsDisplayed()

        openMenu("More actions")
        item("Show hidden files").assertIsOn()
        choose("Show hidden files", steps = 2)
        settle()
        compose.onNodeWithText(".env").assertDoesNotExist()
    }

    @Test
    fun `the focus passes no hidden file`() {
        provider.addFolder(home, *files("-a.txt", ".env", "b.txt"))
        show()
        row("-a.txt").requestFocus()

        press(KeyEvent.KEYCODE_DPAD_DOWN)

        row("b.txt").assertIsFocused()
    }

    @Test
    fun `the row with the focus gives it to one beside it when it is hidden`() {
        provider.addFolder(home, *files(".env", "a.txt"))
        runBlocking { settings.setShowHiddenFiles(true) }
        show()
        row(".env").requestFocus()

        runBlocking { settings.setShowHiddenFiles(false) }
        settle()

        row("a.txt").assertIsFocused()
    }

    @Test
    fun `the list is sorted by type from the sort menu`() {
        provider.addFolder(home, *files("a.zip", "b.gba"))
        show()

        openMenu("Sort")
        choose("Type", steps = 3)
        settle()

        assertEquals(
            FolderSort.Field.Type,
            runBlocking { folderViews.observe(home).first() }.field,
        )
        assertEquals(
            listOf("b.gba", "a.zip"),
            viewModel.tab.listing.entries
                .map { it.name },
        )
    }

    @Test
    fun `a new file is made from the More menu`() {
        show()

        openMenu("More actions")
        choose("New file", steps = 1)
        settle()
        pressInPopup(Key.DirectionDown)
        item("Create").assertIsFocused()
        pressInPopup(Key.ButtonA)

        assertEquals(listOf(JobRequest(JobKind.CreateFile, listOf(home.child("New file.txt")))), jobs.enqueued)
    }
}
