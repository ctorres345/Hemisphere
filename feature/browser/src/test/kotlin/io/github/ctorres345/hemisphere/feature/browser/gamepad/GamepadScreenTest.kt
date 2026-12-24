package io.github.ctorres345.hemisphere.feature.browser.gamepad

import android.view.KeyEvent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions.OnClick
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.requestFocus
import io.github.ctorres345.hemisphere.core.designsystem.InputMode
import io.github.ctorres345.hemisphere.core.fs.testing.folder
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.PaneLayout
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The Browser used with a gamepad alone. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
// Robolectric needs Java 21 for API 35 and up; the build runs on JDK 17 (ADR 0003).
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-hdpi")
class GamepadScreenTest : GamepadScreenFixture() {
    @Test
    fun `open, go back, mark and copy to the other pane without a touch`() {
        show()
        row("Music").requestFocus()
        press(KeyEvent.KEYCODE_BUTTON_A)
        compose.onNodeWithText("song.mp3").assertIsFocused()

        press(KeyEvent.KEYCODE_BUTTON_B)
        row("Music").assertIsFocused()

        press(KeyEvent.KEYCODE_BUTTON_R1)
        row("Music", PaneId.Right).assertIsFocused()
        press(KeyEvent.KEYCODE_BUTTON_A)
        press(KeyEvent.KEYCODE_BUTTON_L1)
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        press(KeyEvent.KEYCODE_BUTTON_Y)
        assertEquals(listOf("a.txt"), selectedNames())

        repeat(3) { press(KeyEvent.KEYCODE_DPAD_UP) }
        compose.onNodeWithContentDescription("Copy to other pane").requestFocus()
        press(KeyEvent.KEYCODE_BUTTON_A)

        assertEquals(listOf(JobKind.Copy), jobs.enqueued.map { it.kind })
        assertEquals(emptyList<String>(), selectedNames())
    }

    @Test
    fun `a copy to an empty folder beside it leaves the focus in the pane it was made in`() {
        val empty = home.child("Empty")
        provider.addFolder(home, folder("Empty"), *files("a.txt"))
        provider.addFolder(empty)
        show()
        row("Empty", PaneId.Right).requestFocus()
        press(KeyEvent.KEYCODE_BUTTON_A)
        press(KeyEvent.KEYCODE_BUTTON_L1)
        row("a.txt").requestFocus()
        press(KeyEvent.KEYCODE_BUTTON_Y)
        compose.onNodeWithContentDescription("Copy to other pane").requestFocus()
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(PaneId.Left, viewModel.state.value.shell.activePane)

        outsideTheApp { provider.addFolder(empty, *files("a.txt")) }

        assertEquals(PaneId.Left, viewModel.state.value.shell.activePane)
        row("a.txt").assertIsFocused()
    }

    @Test
    fun `B clears the selection before it goes back`() {
        show()
        row("Music").requestFocus()
        press(KeyEvent.KEYCODE_BUTTON_A)
        press(KeyEvent.KEYCODE_BUTTON_Y)
        assertEquals(listOf("song.mp3"), selectedNames())

        press(KeyEvent.KEYCODE_BUTTON_B)
        assertEquals(emptyList<String>(), selectedNames())
        assertEquals(music, viewModel.tab.folder)

        press(KeyEvent.KEYCODE_BUTTON_B)
        assertEquals(home, viewModel.tab.folder)
    }

    @Test
    fun `Y held while the focus moves marks the rows it passes, until Y is let go`() {
        show()
        row("a.txt").requestFocus()
        hold(KeyEvent.KEYCODE_BUTTON_Y)
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        assertEquals(listOf("a.txt", "b.txt"), selectedNames())
        letGo(KeyEvent.KEYCODE_BUTTON_Y)

        press(KeyEvent.KEYCODE_DPAD_DOWN)

        row("c.txt").assertIsFocused()
        assertEquals(listOf("a.txt", "b.txt"), selectedNames())
    }

    @Test
    fun `X opens the row's menu, where A chooses and B closes, and the row keeps the focus`() {
        show()
        row("b.txt").requestFocus()
        press(KeyEvent.KEYCODE_BUTTON_X)
        compose.onNodeWithText("Rename").assertIsDisplayed()

        pressInPopup(Key.ButtonB)
        compose.onNodeWithText("Rename").assertDoesNotExist()
        row("b.txt").assertIsFocused()

        press(KeyEvent.KEYCODE_BUTTON_X)
        compose.onNodeWithText("Rename").requestFocus()
        pressInPopup(Key.ButtonA)
        assertTrue(viewModel.state.value.naming != null)

        pressInPopup(Key.ButtonB)
        assertTrue(viewModel.state.value.naming == null)
        row("b.txt").assertIsFocused()
    }

    @Test
    fun `A held while something else takes the input neither opens nor marks the row`() {
        show()
        row("Music").requestFocus()
        hold(KeyEvent.KEYCODE_BUTTON_A)
        takeInputAway(KeyEvent.KEYCODE_BUTTON_A)
        compose.mainClock.advanceTimeBy(2_000)
        settle()

        row("Music").assertIsFocused()
        assertEquals(emptyList<String>(), selectedNames())

        press(KeyEvent.KEYCODE_BUTTON_A)
        row("song.mp3").assertIsFocused()
    }

    @Test
    fun `other buttons do nothing in a menu`() {
        show()
        row("b.txt").requestFocus()
        press(KeyEvent.KEYCODE_BUTTON_X)
        listOf(Key.ButtonY, Key.ButtonX, Key.ButtonL1, Key.ButtonSelect).forEach(::pressInPopup)

        compose.onNodeWithText("Rename").assertIsDisplayed()
        assertEquals(emptyList<String>(), selectedNames())
        assertTrue(dual)
    }

    @Test
    fun `Select switches the layout and the focused row stays focused`() {
        show()
        row("b.txt").requestFocus()
        press(KeyEvent.KEYCODE_BUTTON_SELECT)

        assertEquals(PaneLayout.Single, viewModel.state.value.shell.layout)
        compose.onNodeWithText("b.txt").assertIsFocused()
    }

    @Test
    fun `the selection's open menu outlives a change of input mode`() {
        show()
        press(KeyEvent.KEYCODE_BUTTON_SELECT)
        row("b.txt").requestFocus()
        press(KeyEvent.KEYCODE_BUTTON_Y)
        compose.onNodeWithText("More").performSemanticsAction(OnClick)
        compose.onNodeWithText("Delete forever").assertIsDisplayed()

        mode = InputMode.Touch
        settle()

        compose.onNodeWithText("Delete forever").assertIsDisplayed()
    }

    @Test
    fun `the right stick moves a page at a time and stops at the ends`() {
        provider.addFolder(home, *files(*Array(60) { "f%02d.txt".format(it) }))
        show()
        row("f00.txt").requestFocus()

        page(down = true)
        val second = focusedName().drop(1).take(2).toInt()
        assertTrue("moved to $second", second in 5..12)
        repeat(20) {
            page(down = true)
        }
        assertEquals("f59.txt", focusedName())

        page(down = false)
        assertEquals(59 - second, focusedName().drop(1).take(2).toInt())
    }
}
