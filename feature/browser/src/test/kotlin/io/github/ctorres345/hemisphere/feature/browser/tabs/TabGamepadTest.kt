package io.github.ctorres345.hemisphere.feature.browser.tabs

import android.view.KeyEvent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.requestFocus
import io.github.ctorres345.hemisphere.core.fs.testing.file
import io.github.ctorres345.hemisphere.core.fs.testing.folder
import io.github.ctorres345.hemisphere.feature.browser.gamepad.GamepadScreenFixture
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneId
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneIntent
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneState
import io.github.ctorres345.hemisphere.feature.browser.search.SearchIntent
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Tabs with a gamepad: L2 and R2, the row of tabs, and where the focus goes. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-hdpi")
class TabGamepadTest : GamepadScreenFixture() {
    private val songs = files(*Array(40) { "song %02d.mp3".format(it) })

    private val left: PaneState
        get() =
            viewModel.state.value.panes
                .getValue(PaneId.Left)

    /** The row [name] in the left pane, and not a tab of that name. */
    private fun item(name: String) =
        compose.onAllNodes(hasText(name) and !hasContentDescription("tab", substring = true))[0]

    private fun chip(
        name: String,
        place: Int,
        of: Int,
    ) = compose.onNodeWithContentDescription("$name, tab $place of $of")

    @Before
    fun fillMusic() {
        provider.addFolder(music, *songs)
    }

    /** Two tabs: home, and Music, which shows. */
    private fun showTwoTabs() {
        show()
        item("Music").requestFocus()
        openInNewTab()
    }

    /** "Open in new tab" is the first item in the menu of the focused folder. */
    private fun openInNewTab() {
        press(KeyEvent.KEYCODE_BUTTON_X)
        compose.onNodeWithText("Open in new tab").requestFocus()
        pressInPopup(Key.Enter)
    }

    @Test
    fun `a folder opened in a new tab has the focus on its first row`() {
        showTwoTabs()

        assertEquals(listOf(home, music), left.tabs.map { it.folder })
        item("song 00.mp3").assertIsFocused()
        chip("Music", place = 2, of = 2).assertIsSelected()
    }

    @Test
    fun `L2 and R2 switch tabs, and the focus goes back to the row it was on in each`() {
        showTwoTabs()
        repeat(25) { press(KeyEvent.KEYCODE_DPAD_DOWN) }
        item("song 25.mp3").assertIsFocused()

        press(KeyEvent.KEYCODE_BUTTON_L2)
        assertEquals(home, left.tab.folder)
        item("Music").assertIsFocused()
        press(KeyEvent.KEYCODE_DPAD_DOWN)

        press(KeyEvent.KEYCODE_BUTTON_R2)
        assertEquals(music, left.tab.folder)
        item("song 25.mp3").assertIsFocused()
        press(KeyEvent.KEYCODE_BUTTON_R2)
        item("a.txt").assertIsFocused()
    }

    @Test
    fun `two tabs on one folder each keep their own place`() {
        showTwoTabs()
        press(KeyEvent.KEYCODE_BUTTON_L2)
        openInNewTab()
        repeat(20) { press(KeyEvent.KEYCODE_DPAD_DOWN) }
        item("song 20.mp3").assertIsFocused()

        press(KeyEvent.KEYCODE_BUTTON_L2)
        item("song 00.mp3").assertIsFocused()
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        press(KeyEvent.KEYCODE_BUTTON_R2)
        item("song 20.mp3").assertIsFocused()
        press(KeyEvent.KEYCODE_BUTTON_L2)
        item("song 01.mp3").assertIsFocused()
    }

    @Test
    fun `with one tab there is no row of tabs, and L2 and R2 do nothing`() {
        show()
        item("a.txt").requestFocus()

        press(KeyEvent.KEYCODE_BUTTON_R2)

        item("a.txt").assertIsFocused()
        compose.onAllNodesWithContentDescription("tab 1 of", substring = true).assertCountEquals(0)
        compose.onAllNodesWithContentDescription("New tab").assertCountEquals(0)
    }

    @Test
    fun `a tab closed in the row leaves the focus on the one beside it, and the last to go on the rows`() {
        showTwoTabs()
        press(KeyEvent.KEYCODE_BUTTON_L2)
        openInNewTab()
        chip("Music", place = 3, of = 3).assertIsSelected()
        compose.onNodeWithContentDescription("Close tab Music").requestFocus()

        press(KeyEvent.KEYCODE_BUTTON_A)
        chip("Music", place = 2, of = 2).assertIsFocused().assertIsSelected()

        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.onNodeWithContentDescription("Close tab Music").assertIsFocused()
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(listOf(home), left.tabs.map { it.folder })
        compose.onNode(isFocused() and hasAnyAncestor(paneCalled(PaneId.Left))).assertExists()
        item("Music").assertIsFocused()
    }

    @Test
    fun `with the focus in the row, L2 moves it to the tab that shows, and A keeps it there`() {
        showTwoTabs()
        compose.onNodeWithContentDescription("Close tab Music").requestFocus()

        press(KeyEvent.KEYCODE_BUTTON_L2)
        chip(HOME, place = 1, of = 2).assertIsFocused().assertIsSelected()

        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        chip("Music", place = 2, of = 2).assertIsFocused()
        press(KeyEvent.KEYCODE_BUTTON_A)
        chip("Music", place = 2, of = 2).assertIsFocused().assertIsSelected()
    }

    @Test
    fun `the D-pad goes from the rows up to the tabs, and New tab puts the focus on the rows of the new one`() {
        showTwoTabs()
        press(KeyEvent.KEYCODE_DPAD_UP)
        press(KeyEvent.KEYCODE_DPAD_UP)
        compose.onNode(isFocused() and hasContentDescription("tab", substring = true)).assertExists()

        compose.onNodeWithContentDescription("New tab").requestFocus()
        press(KeyEvent.KEYCODE_BUTTON_A)

        assertEquals(listOf(home, music, home), left.tabs.map { it.folder })
        item("Music").assertIsFocused()
    }

    @Test
    fun `an empty folder in another tab takes the focus as a whole, and L2 goes back`() {
        provider.addFolder(home, folder("Empty"), folder("Music"), file("a.txt"))
        provider.addFolder(home.child("Empty"))
        show()
        item("Empty").requestFocus()
        openInNewTab()
        // The pane holds the focus as a whole, which no node shows: Up goes on to its own header from there.
        press(KeyEvent.KEYCODE_DPAD_UP)
        compose.onNode(isFocused() and hasAnyAncestor(paneCalled(PaneId.Left))).assertExists()

        press(KeyEvent.KEYCODE_BUTTON_L2)

        item("Empty").assertIsFocused()
    }

    @Test
    fun `in Single, More opens and closes a tab`() {
        show()
        press(KeyEvent.KEYCODE_BUTTON_SELECT)
        fromMenu("New tab")
        assertEquals(2, left.tabs.size)
        chip(HOME, place = 2, of = 2).assertIsSelected()

        fromMenu("Close tab")

        assertEquals(1, left.tabs.size)
    }

    private fun fromMenu(item: String) {
        compose.onNodeWithContentDescription("More actions").requestFocus()
        press(KeyEvent.KEYCODE_BUTTON_A)
        compose.onNodeWithText(item).requestFocus()
        pressInPopup(Key.Enter)
    }

    @Test
    fun `a search in one tab is still there after a look at another`() {
        showTwoTabs()
        viewModel.send(
            PaneIntent.Search(
                SearchIntent.Open(from = music, leaving = null),
            ),
        )
        viewModel.send(
            PaneIntent.Search(
                SearchIntent.Type("song 07"),
            ),
        )
        settle()
        main.dispatcher.scheduler.advanceTimeBy(1_000)
        settle()
        item("song 07.mp3").requestFocus()

        press(KeyEvent.KEYCODE_BUTTON_L2)
        item("Music").assertExists()
        press(KeyEvent.KEYCODE_BUTTON_R2)
        main.dispatcher.scheduler.advanceTimeBy(1_000)
        settle()

        assertEquals("song 07", left.tab.search?.text)
        item("song 07.mp3").assertIsFocused()
    }

    private companion object {
        /** The name of the storage in memory. */
        const val HOME = "Test volume"
    }
}
