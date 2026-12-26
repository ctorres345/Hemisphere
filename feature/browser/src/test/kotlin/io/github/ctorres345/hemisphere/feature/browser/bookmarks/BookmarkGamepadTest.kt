package io.github.ctorres345.hemisphere.feature.browser.bookmarks

import android.view.KeyEvent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.requestFocus
import io.github.ctorres345.hemisphere.feature.browser.BrowserIntent
import io.github.ctorres345.hemisphere.feature.browser.gamepad.GamepadScreenFixture
import io.github.ctorres345.hemisphere.feature.browser.rename.NameIntent
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Bookmarks in Places with a gamepad: the drawer in Single and the rail in Dual. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-hdpi")
class BookmarkGamepadTest : GamepadScreenFixture() {
    private val art = home.child("Art")
    private val inPlaces =
        hasAnyAncestor(SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, "Places"))
    private val focused = compose.onNode(isFocused())

    private fun place(label: String) =
        compose.onNode((hasText(label) or hasContentDescription(label)) and hasClickAction() and inPlaces)

    private val savedNames
        get() =
            viewModel.state.value.bookmarks.saved
                .map { it.name }

    private fun showWithBookmarks(vararg names: String) {
        provider.addFolder(art)
        runBlocking { names.forEach { bookmarks.add(home.child(it), it) } }
        show()
    }

    private fun showInSingle(vararg names: String) {
        showWithBookmarks(*names)
        press(KeyEvent.KEYCODE_BUTTON_SELECT)
        compose.onNode(hasContentDescription("Places") and hasClickAction()).requestFocus()
        press(KeyEvent.KEYCODE_BUTTON_A)
    }

    private fun down(times: Int) = repeat(times) { press(KeyEvent.KEYCODE_DPAD_DOWN) }

    @Test
    fun `in the drawer the D-pad reaches the bookmarks, and A opens one`() {
        showInSingle("Art")
        down(1)
        place("Art").assertIsFocused()

        press(KeyEvent.KEYCODE_BUTTON_A)

        assertEquals(art, viewModel.tab.folder)
        place("Art").assertDoesNotExist()
        press(KeyEvent.KEYCODE_BUTTON_B)
        assertEquals(home, viewModel.tab.folder)
    }

    @Test
    fun `in the rail the D-pad reaches the bookmarks, and A opens one in the pane it came from`() {
        showWithBookmarks("Music")
        row("a.txt").requestFocus()
        press(KeyEvent.KEYCODE_BUTTON_R1)
        press(KeyEvent.KEYCODE_BUTTON_L1)
        place("Music").requestFocus()
        settle()
        place("Music").assertIsFocused()

        press(KeyEvent.KEYCODE_BUTTON_A)

        assertEquals(music, viewModel.tab.folder)
        compose.onNodeWithText("song.mp3").assertIsFocused()
    }

    @Test
    fun `the button beside a bookmark renames it, and the focus stays in the drawer`() {
        showInSingle("Art")
        down(1)
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        focused.assert(hasContentDescription("Actions for Art"))

        press(KeyEvent.KEYCODE_BUTTON_A)
        pressInPopup(Key.Enter)
        compose.onNodeWithText("Rename bookmark").assertExists()
        viewModel.onIntent(
            BrowserIntent.Bookmark(BookmarkIntent.Naming(NameIntent.Edit("Drawings"))),
        )
        settle()
        compose.onNode(hasText("Rename") and hasClickAction()).requestFocus()
        pressInPopup(Key.Enter)

        assertEquals(listOf("Drawings"), savedNames)
        compose.onNodeWithText("Rename bookmark").assertDoesNotExist()
        compose.onNode(isFocused() and inPlaces).assertExists()
    }

    @Test
    fun `a removed bookmark leaves the focus in the drawer`() {
        showInSingle("Art", "Music")
        down(1)
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        press(KeyEvent.KEYCODE_BUTTON_A)
        pressInPopup(Key.DirectionDown)
        pressInPopup(Key.Enter)

        assertEquals(listOf("Music"), savedNames)
        compose.onNode(isFocused() and inPlaces).assertExists()
    }

    @Test
    fun `a removed bookmark leaves the focus in the rail`() {
        showWithBookmarks("Art")
        place("Art").requestFocus()
        settle()
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        focused.assert(hasContentDescription("Actions for Art"))
        press(KeyEvent.KEYCODE_BUTTON_A)
        pressInPopup(Key.DirectionDown)
        pressInPopup(Key.Enter)

        assertEquals(emptyList<String>(), savedNames)
        compose.onNode(isFocused() and inPlaces).assertExists()
    }

    @Test
    fun `X opens the menu of the bookmark with the focus, in the drawer and in the rail`() {
        showInSingle("Art")
        down(1)
        press(KeyEvent.KEYCODE_BUTTON_X)
        compose.onNodeWithText("Remove bookmark").assertExists()

        pressInPopup(Key.Escape)
        press(KeyEvent.KEYCODE_BUTTON_B)
        press(KeyEvent.KEYCODE_BUTTON_SELECT)
        place("Art").requestFocus()
        settle()
        press(KeyEvent.KEYCODE_BUTTON_X)
        compose.onNodeWithText("Remove bookmark").assertExists()
    }

    @Test
    fun `a long-press on a bookmark opens its menu`() {
        showInSingle("Art")

        place("Art").performTouchInput { longClick() }
        compose.onNodeWithText("Remove bookmark").assertExists()
    }

    @Test
    fun `a bookmark of a deleted folder can be removed where it opened, and Retry gets the focus`() {
        showInSingle("Gone")
        down(1)
        press(KeyEvent.KEYCODE_BUTTON_A)
        compose.onNode(hasText("Retry") and hasClickAction()).assertIsFocused()

        press(KeyEvent.KEYCODE_DPAD_DOWN)
        focused.assert(hasText("Remove bookmark"))
        press(KeyEvent.KEYCODE_BUTTON_A)

        assertEquals(emptyList<String>(), savedNames)
        compose.onNodeWithText("Remove bookmark").assertDoesNotExist()
        compose.onNode(hasText("Retry") and hasClickAction()).assertIsFocused()
    }
}
