package io.github.ctorres345.hemisphere.feature.browser.gamepad

import android.view.KeyEvent
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.requestFocus
import androidx.test.platform.app.InstrumentationRegistry
import io.github.ctorres345.hemisphere.core.designsystem.InputMode
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneId
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** HEM-126: with Places opened by a tap over the left pane, the gamepad acts on Places. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
// Robolectric needs Java 21 for API 35 and up; the build runs on JDK 17 (ADR 0003).
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-hdpi")
class TappedPlacesTest : GamepadScreenFixture() {
    private val places = SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, "Places")
    private val focusInPlaces = isFocused() and hasAnyAncestor(places)
    private val expanded = hasText("Trash") and hasClickAction() and hasAnyAncestor(places)

    @Test
    fun `the gamepad taking over puts the focus in Places, and A opens nothing behind it`() {
        show()
        row("Music").requestFocus()
        repeat(3) {
            tapPlaces()
            gamepadTakesOver()
            compose.onNode(focusInPlaces).assertExists()

            press(KeyEvent.KEYCODE_DPAD_DOWN)
            compose.onNode(focusInPlaces).assertExists()
            moveDownToSettings()
            press(KeyEvent.KEYCODE_BUTTON_A)
            assertEquals(home, viewModel.tab.folder)
            if (compose.onAllNodes(expanded).fetchSemanticsNodes().isNotEmpty()) press(KeyEvent.KEYCODE_BUTTON_B)
        }
    }

    private fun moveDownToSettings() = repeat(3) { press(KeyEvent.KEYCODE_DPAD_DOWN) }

    @Test
    fun `B closes Places and gives the focus back to the row that had it`() {
        show()
        PaneId.entries.forEach { pane ->
            row("b.txt", pane).requestFocus()
            tapPlaces()
            gamepadTakesOver()
            press(KeyEvent.KEYCODE_DPAD_DOWN)

            press(KeyEvent.KEYCODE_BUTTON_B)

            compose.onNode(expanded).assertDoesNotExist()
            row("b.txt", pane).assertIsFocused()
            assertEquals(pane, viewModel.state.value.shell.activePane)
        }
    }

    @Test
    fun `paging does not move the rows behind Places nor take the focus there`() {
        show()
        row("Music").requestFocus()
        tapPlaces()
        gamepadTakesOver()

        page(down = true)
        settle()

        compose.onNode(focusInPlaces).assertExists()
        compose.onNode(expanded).assertExists()
    }

    @Test
    fun `Right leaves Places for the pane and closes it`() {
        show()
        row("Music").requestFocus()
        tapPlaces()
        gamepadTakesOver()

        press(KeyEvent.KEYCODE_DPAD_RIGHT)

        compose.onNode(expanded).assertDoesNotExist()
        compose.onNode(focusInPlaces).assertDoesNotExist()
    }

    /** A finger on the rail: the window goes to touch mode first, where nothing has the focus. */
    private fun tapPlaces() {
        touch()
        mode = InputMode.Touch
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Trash").performClick()
        compose.waitForIdle()
        compose.onNode(expanded).assertExists()
    }

    /** What the first button after a touch does: Android leaves touch mode and gives something the focus. */
    private fun gamepadTakesOver() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        mode = InputMode.Gamepad
        settle()
    }
}
