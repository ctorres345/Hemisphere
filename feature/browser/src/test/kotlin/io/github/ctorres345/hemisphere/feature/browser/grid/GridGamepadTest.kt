package io.github.ctorres345.hemisphere.feature.browser.grid

import android.view.KeyEvent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.requestFocus
import io.github.ctorres345.hemisphere.core.fs.testing.folder
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.LayoutPin
import io.github.ctorres345.hemisphere.core.model.Orientation
import io.github.ctorres345.hemisphere.core.model.ViewMode
import io.github.ctorres345.hemisphere.feature.browser.gamepad.GamepadScreenFixture
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneId
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneIntent
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A folder shown as a grid, with a gamepad alone. The phone's width has room for three tiles. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h914dp-port-hdpi")
class GridGamepadTest : GamepadScreenFixture() {
    private val many = Array(60) { "f%02d.txt".format(it) }

    private fun showAsGrid(folder: FsPath = home) {
        runBlocking { folderViews.setView(folder, ViewMode.Grid) }
        show()
    }

    private fun tile(name: String) = compose.onNode(hasText(name) and hasClickAction())

    private fun top(name: String) = tile(name).getUnclippedBoundsInRoot().top

    @Test
    fun `the D-pad moves in four directions`() {
        provider.addFolder(home, *files(*many))
        showAsGrid()
        assertEquals(top("f00.txt"), top("f02.txt"))
        assertTrue(top("f03.txt") > top("f02.txt"))
        row("f00.txt").requestFocus()

        listOf(
            KeyEvent.KEYCODE_DPAD_RIGHT to "f01.txt",
            KeyEvent.KEYCODE_DPAD_DOWN to "f04.txt",
            KeyEvent.KEYCODE_DPAD_LEFT to "f03.txt",
            KeyEvent.KEYCODE_DPAD_UP to "f00.txt",
        ).forEach { (button, name) ->
            press(button)
            row(name).assertIsFocused()
        }
    }

    @Test
    fun `down goes on past the last line in view, in the same column`() {
        provider.addFolder(home, *files(*many))
        showAsGrid()
        row("f01.txt").requestFocus()

        // One line at a time: the line it came from stays in view, on the way back too.
        (4..37 step 3).forEach { next ->
            press(KeyEvent.KEYCODE_DPAD_DOWN)
            assertEquals("f%02d.txt".format(next), focusedName())
            tile("f%02d.txt".format(next)).assertIsDisplayed()
            tile("f%02d.txt".format(next - 3)).assertIsDisplayed()
        }
        (34 downTo 1 step 3).forEach { next ->
            press(KeyEvent.KEYCODE_DPAD_UP)
            assertEquals("f%02d.txt".format(next), focusedName())
            tile("f%02d.txt".format(next + 3)).assertIsDisplayed()
        }
    }

    @Test
    fun `a page moves by whole lines, in the same column, and stops at the ends`() {
        provider.addFolder(home, *files(*many))
        showAsGrid()
        row("f01.txt").requestFocus()

        page(down = true)
        val second = focusedName().drop(1).take(2).toInt()
        assertTrue("moved to $second", second in 4..20 && second % 3 == 1)
        tile(focusedName()).assertIsDisplayed()

        repeat(20) { page(down = true) }
        assertEquals("f59.txt", focusedName())
        repeat(20) { page(down = false) }
        assertEquals("f00.txt", focusedName())
    }

    @Test
    fun `A opens a folder's tile and B comes back to it, in the folder's own view`() {
        val folders = Array(60) { folder("d%02d".format(it)) }
        provider.addFolder(home, *folders)
        provider.addFolder(home.child("d31"), *files("in.txt"))
        showAsGrid()
        row("d01").requestFocus()
        repeat(10) { press(KeyEvent.KEYCODE_DPAD_DOWN) }
        row("d31").assertIsFocused()
        val before = top("d31")

        press(KeyEvent.KEYCODE_BUTTON_A)
        compose.onNodeWithText("in.txt").assertIsFocused()
        assertEquals(ViewMode.List, viewModel.tab.listing.view)
        press(KeyEvent.KEYCODE_BUTTON_B)

        assertEquals(ViewMode.Grid, viewModel.tab.listing.view)
        row("d31").assertIsFocused()
        assertEquals(before, top("d31"))
    }

    @Test
    fun `Y marks a tile, and held marks those the focus passes`() {
        showAsGrid()
        row("Music").requestFocus()
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        hold(KeyEvent.KEYCODE_BUTTON_Y)
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        letGo(KeyEvent.KEYCODE_BUTTON_Y)

        assertEquals(listOf("a.txt", "b.txt"), selectedNames())
    }

    @Test
    fun `X opens the tile's menu, and the tile keeps the focus`() {
        showAsGrid()
        row("b.txt").requestFocus()

        press(KeyEvent.KEYCODE_BUTTON_X)
        compose.onNodeWithText("Rename").assertIsDisplayed()
        pressInPopup(Key.ButtonB)

        row("b.txt").assertIsFocused()
    }

    @Test
    @Config(qualifiers = "w960dp-h540dp-land-hdpi")
    fun `in Dual each pane has its own view, and L1 and R1 go to the tile left before`() {
        runBlocking { folderViews.setView(music, ViewMode.Grid) }
        provider.addFolder(music, *files("one.mp3", "two.mp3", "three.mp3"))
        show()
        row("Music").requestFocus()
        press(KeyEvent.KEYCODE_BUTTON_A)
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        tile("three.mp3").assertIsFocused()

        press(KeyEvent.KEYCODE_BUTTON_R1)
        tile("Music").assertIsFocused()
        press(KeyEvent.KEYCODE_BUTTON_L1)

        tile("three.mp3").assertIsFocused()
        assertEquals(top("one.mp3"), top("two.mp3"))
        assertTrue(top("a.txt") > top("Music"))
        assertEquals(
            ViewMode.List,
            viewModel.state.value.panes
                .getValue(PaneId.Right)
                .tab.listing.view,
        )
    }

    @Test
    fun `the More menu shows the folder as a grid and as a list again, at the same place`() {
        provider.addFolder(home, *files(*many))
        show()
        row("f00.txt").requestFocus()
        repeat(2) { page(down = true) }
        val focused = focusedName()

        listOf(ViewMode.Grid, ViewMode.List).forEach { view ->
            compose.onNodeWithContentDescription("More actions").requestFocus()
            press(KeyEvent.KEYCODE_BUTTON_A)
            val item = compose.onNode(hasText("Grid view") and hasClickAction())
            if (view == ViewMode.Grid) item.assertIsOff() else item.assertIsOn()
            item.requestFocus()
            pressInPopup(Key.ButtonA)
            settle()

            assertEquals(view, viewModel.tab.listing.view)
            assertEquals(view, runBlocking { folderViews.observeView(home).first() })
            tile(focused).assertIsDisplayed()
        }
    }

    @Test
    @Config(qualifiers = "w960dp-h540dp-land-hdpi")
    fun `on a wide, short screen the last tile in view is still there as a row`() {
        provider.addFolder(home, *files(*many))
        runBlocking { settings.setLayoutPin(Orientation.Landscape, LayoutPin.Single) }
        showAsGrid()
        row("f00.txt").requestFocus()
        repeat(3) { page(down = true) }
        repeat(5) { press(KeyEvent.KEYCODE_DPAD_RIGHT) }
        val focused = focusedName()

        viewModel.send(PaneIntent.View(ViewMode.List, from = home))
        settle()

        assertEquals(ViewMode.List, viewModel.tab.listing.view)
        tile(focused).assertIsDisplayed()
    }

    @Test
    fun `another view keeps the selection`() {
        show()
        row("b.txt").requestFocus()
        press(KeyEvent.KEYCODE_BUTTON_Y)

        viewModel.send(PaneIntent.View(ViewMode.Grid, from = home))
        settle()

        assertEquals(ViewMode.Grid, viewModel.tab.listing.view)
        tile("b.txt").assertIsSelected()
    }
}
