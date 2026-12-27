package io.github.ctorres345.hemisphere.feature.browser.gamepad

import android.view.KeyEvent
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.requestFocus
import io.github.ctorres345.hemisphere.core.fs.testing.FsCall
import io.github.ctorres345.hemisphere.core.fs.testing.folder
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneId
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Where the D-pad goes from the rows, and that the focus stays on its row when the folder changes. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-hdpi")
class FocusOrderTest : GamepadScreenFixture() {
    @Test
    fun `up from the first row is the path, and down comes back`() {
        show()
        row("Music").requestFocus()
        press(KeyEvent.KEYCODE_BUTTON_A)
        row("song.mp3").assertIsFocused()

        press(KeyEvent.KEYCODE_DPAD_UP)
        crumb("Test volume").assertIsFocused()

        press(KeyEvent.KEYCODE_DPAD_DOWN)
        row("song.mp3").assertIsFocused()
    }

    @Test
    fun `left from the left pane is the rail, and right comes back`() {
        show()
        row("Music").requestFocus()

        press(KeyEvent.KEYCODE_DPAD_LEFT)
        compose.onNode(isFocused() and hasAnyAncestor(places)).assertExists()

        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertEquals(PaneId.Left, viewModel.state.value.shell.activePane)
        compose.onNode(isFocused() and hasAnyAncestor(places)).assertDoesNotExist()
    }

    @Test
    fun `Y held on Places marks nothing when the focus moves into the rows`() {
        show()
        row("a.txt").requestFocus()
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        compose.onNode(isFocused() and hasAnyAncestor(places)).assertExists()

        hold(KeyEvent.KEYCODE_BUTTON_Y)
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        press(KeyEvent.KEYCODE_DPAD_DOWN)

        compose.onNode(isFocused() and hasAnyAncestor(places)).assertDoesNotExist()
        assertEquals(emptyList<String>(), selectedNames())
    }

    @Test
    fun `Y held on Places leaves the marked rows as they were`() {
        show()
        row("c.txt").requestFocus()
        press(KeyEvent.KEYCODE_BUTTON_Y)
        assertEquals(listOf("c.txt"), selectedNames())
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        compose.onNode(isFocused() and hasAnyAncestor(places)).assertExists()

        hold(KeyEvent.KEYCODE_BUTTON_Y)
        press(KeyEvent.KEYCODE_DPAD_RIGHT)

        compose.onNode(isFocused() and hasAnyAncestor(places)).assertDoesNotExist()
        row("c.txt").assertIsNotFocused()
        assertEquals(listOf("c.txt"), selectedNames())
    }

    @Test
    fun `right from the left pane is the row beside it, and left comes back`() {
        show()
        row("a.txt").requestFocus()

        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        row("a.txt", PaneId.Right).assertIsFocused()
        assertEquals(PaneId.Right, viewModel.state.value.shell.activePane)

        press(KeyEvent.KEYCODE_DPAD_LEFT)
        row("a.txt").assertIsFocused()
    }

    @Test
    fun `the focused row keeps the focus when rows appear above it`() {
        show()
        row("b.txt").requestFocus()

        outsideTheApp {
            provider.addFolder(home, folder("Alarms"), folder("Music"), *files("a.txt", "a1.txt", "b.txt", "c.txt"))
        }

        compose.onAllNodesWithText("a1.txt")[0].assertExists()
        row("b.txt").assertIsFocused()
    }

    @Test
    fun `the row that takes the place of a deleted one takes the focus`() {
        show()
        row("b.txt").requestFocus()

        outsideTheApp { provider.delete(home.child("b.txt")) }

        row("c.txt").assertIsFocused()
    }

    @Test
    fun `the last row takes the focus when the one below it is deleted`() {
        show()
        row("c.txt", PaneId.Right).requestFocus()

        outsideTheApp { provider.delete(home.child("c.txt")) }

        row("b.txt", PaneId.Right).assertIsFocused()
        assertEquals(PaneId.Right, viewModel.state.value.shell.activePane)
    }

    @Test
    fun `an empty folder keeps the focus in its pane, and B goes back to its row`() {
        provider.addFolder(home, folder("Empty"), *files("a.txt"))
        provider.addFolder(home.child("Empty"))
        show()
        PaneId.entries.forEach { pane ->
            row("Empty", pane).requestFocus()
            press(KeyEvent.KEYCODE_BUTTON_A)
            compose.onNode(isFocused() and hasAnyAncestor(places)).assertDoesNotExist()
            assertEquals(pane, viewModel.state.value.shell.activePane)

            press(KeyEvent.KEYCODE_BUTTON_B)
            row("Empty", pane).assertIsFocused()
        }
    }

    @Test
    fun `from an empty folder the D-pad reaches New folder in both layouts`() {
        provider.addFolder(home, folder("Empty"), *files("a.txt"))
        provider.addFolder(home.child("Empty"))
        show()
        row("Empty").requestFocus()
        press(KeyEvent.KEYCODE_BUTTON_A)
        compose.onNodeWithText("New folder").assertIsNotFocused()
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNodeWithText("New folder").assertIsFocused()

        press(KeyEvent.KEYCODE_BUTTON_B)
        press(KeyEvent.KEYCODE_BUTTON_SELECT)
        row("Empty").requestFocus()
        press(KeyEvent.KEYCODE_BUTTON_A)
        compose.onNodeWithText("New folder").assertIsNotFocused()
        repeat(2) { press(KeyEvent.KEYCODE_DPAD_DOWN) }
        compose.onNodeWithText("New folder").assertIsFocused()
    }

    @Test
    fun `a file that arrives while New folder has the focus gets it, in both layouts`() {
        val empty = home.child("Empty")
        provider.addFolder(home, folder("Empty"), *files("a.txt"))
        provider.addFolder(empty)
        show()
        press(KeyEvent.KEYCODE_BUTTON_SELECT)
        listOf("one.txt", "two.txt").forEach { name ->
            row("Empty").requestFocus()
            press(KeyEvent.KEYCODE_BUTTON_A)
            repeat(if (dual) 1 else 2) { press(KeyEvent.KEYCODE_DPAD_DOWN) }
            compose.onNodeWithText("New folder").assertIsFocused()

            outsideTheApp { provider.addFolder(empty, *files(name)) }
            row(name).assertIsFocused()

            outsideTheApp { provider.addFolder(empty) }
            press(KeyEvent.KEYCODE_BUTTON_B)
            press(KeyEvent.KEYCODE_BUTTON_SELECT)
        }
    }

    @Test
    fun `in Single, the only row deleted leaves the focus on the screen`() {
        provider.addFolder(home, *files("a.txt"))
        show()
        press(KeyEvent.KEYCODE_BUTTON_SELECT)
        row("a.txt").requestFocus()

        outsideTheApp { provider.delete(home.child("a.txt")) }

        compose.onNode(isFocused()).assertExists()
    }

    @Test
    fun `a folder opened in either pane never sends the focus to Places, and going back finds its row`() {
        provider.addFolder(music, *files("only.txt"))
        show()
        // HEM-111: the left pane inside a folder with one file, and the D-pad across to the right pane.
        row("Music").requestFocus()
        openWatchingPlaces()
        row("only.txt").assertIsFocused()
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertEquals(PaneId.Right, viewModel.state.value.shell.activePane)

        val right = compose.onAllNodes(hasText("Music") and hasClickAction()).onLast()
        right.requestFocus()
        openWatchingPlaces()
        compose.onAllNodesWithText("only.txt")[1].assertIsFocused()

        press(KeyEvent.KEYCODE_BUTTON_B)
        right.assertIsFocused()
        press(KeyEvent.KEYCODE_BUTTON_L1)
        press(KeyEvent.KEYCODE_BUTTON_B)
        row("Music").assertIsFocused()
    }

    @Test
    fun `a folder that is slow to list does not take the focus back from Places`() {
        show()
        row("Music").requestFocus()
        val stall = provider.stallNext(FsCall.List)
        press(KeyEvent.KEYCODE_BUTTON_A)
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        compose.onNode(isFocused() and hasAnyAncestor(places)).assertExists()

        stall.release()
        settle()

        compose.onNodeWithText("song.mp3").assertExists()
        compose.onNode(isFocused() and hasAnyAncestor(places)).assertExists()
    }

    @Test
    fun `L1 right after a touch goes to the left pane and stays there`() {
        show()
        row("a.txt").requestFocus()
        row("b.txt", PaneId.Right).requestFocus()
        settle()
        touch()

        press(KeyEvent.KEYCODE_BUTTON_L1)

        assertEquals(PaneId.Left, viewModel.state.value.shell.activePane)
        row("a.txt").assertIsFocused()
    }

    private fun openWatchingPlaces() {
        compose.mainClock.autoAdvance = false
        hold(KeyEvent.KEYCODE_BUTTON_A)
        letGo(KeyEvent.KEYCODE_BUTTON_A)
        repeat(FRAMES) {
            compose.mainClock.advanceTimeByFrame()
            compose.onNode(isFocused() and hasAnyAncestor(places)).assertDoesNotExist()
        }
        compose.mainClock.autoAdvance = true
        settle()
    }

    private fun crumb(label: String) = compose.onAllNodes(hasText(label) and hasClickAction()).onFirst()

    private val places = SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, "Places")

    private companion object {
        const val FRAMES = 6
    }
}
