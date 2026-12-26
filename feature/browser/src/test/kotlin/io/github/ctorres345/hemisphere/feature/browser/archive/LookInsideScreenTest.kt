package io.github.ctorres345.hemisphere.feature.browser.archive

import android.view.KeyEvent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.requestFocus
import io.github.ctorres345.hemisphere.core.designsystem.InputMode
import io.github.ctorres345.hemisphere.core.fs.testing.folder
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.insideArchive
import io.github.ctorres345.hemisphere.feature.browser.gamepad.GamepadScreenFixture
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The inside of an archive on screen, by touch and with a gamepad (HEM-134). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
// Robolectric needs Java 21 for API 35 and up; the build runs on JDK 17 (ADR 0003).
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-hdpi")
class LookInsideScreenTest : GamepadScreenFixture() {
    private val zip = home.child("b.zip")
    private val places = SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, "Places")

    @Before
    fun addArchive() {
        provider.addFolder(home, folder("Music"), *files("a.txt", "b.zip", "disc.iso"))
        provider.addFolder(zip.insideArchive(), folder("saves"), *files("read.me"))
        provider.addFolder(home.child("disc.iso").insideArchive(), *files("SYSTEM.CNF"))
    }

    @Test
    fun `A opens an archive, and B on its top folder gives the focus back to it`() {
        show()
        row("b.zip").requestFocus()

        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(zip.insideArchive(), viewModel.tab.folder)
        row("saves").assertIsFocused()

        press(KeyEvent.KEYCODE_BUTTON_B)
        assertEquals(home, viewModel.tab.folder)
        row("b.zip").assertIsFocused()
    }

    @Test
    fun `a gamepad looks inside the image of a disc from its menu, and comes back to it`() {
        show()
        row("disc.iso").requestFocus()
        press(KeyEvent.KEYCODE_BUTTON_X)
        compose.onNodeWithText("Look inside").requestFocus()
        pressInPopup(Key.ButtonA)
        row("SYSTEM.CNF").assertIsFocused()

        press(KeyEvent.KEYCODE_BUTTON_B)
        row("disc.iso").assertIsFocused()
    }

    @Test
    @Config(qualifiers = "w411dp-h914dp-port-hdpi")
    fun `on a phone the inside has no Paste here and no New folder`() {
        mode = InputMode.Touch
        show()
        row("a.txt").requestFocus()
        press(KeyEvent.KEYCODE_BUTTON_Y)
        compose.onNodeWithText("Copy").performClick()
        settle()
        compose.onNodeWithText("Paste here").assertIsDisplayed()

        row("b.zip").performClick()
        settle()
        compose.onNodeWithContentDescription("Clear clipboard").assertIsDisplayed()
        compose.onNodeWithText("Paste here").assertDoesNotExist()
        compose.onNodeWithContentDescription("More actions").performClick()
        settle()
        compose.onNodeWithText("New tab").assertIsDisplayed()
        for (item in listOf("New folder", "New file", "Add bookmark")) {
            compose.onNodeWithText(item).assertDoesNotExist()
        }
    }

    @Test
    fun `an image of an unknown kind says so, and Open with stays in its menu`() {
        provider.failNext(home.child("disc.iso").insideArchive(), FsError.Unsupported)
        show()
        row("disc.iso").requestFocus()
        press(KeyEvent.KEYCODE_BUTTON_X)
        compose.onNodeWithText("Look inside").requestFocus()
        pressInPopup(Key.ButtonA)
        compose
            .onNodeWithText("Hemisphere can't look inside this file. Another app may still open it.")
            .assertIsDisplayed()

        press(KeyEvent.KEYCODE_BUTTON_B)
        press(KeyEvent.KEYCODE_BUTTON_X)
        compose.onNodeWithText("Open with").assertIsDisplayed()
    }

    @Test
    fun `the focus stays in a pane whose archive cannot be read, in Dual and in Single`() {
        show()
        repeat(2) {
            provider.failNext(zip.insideArchive(), FsError.Damaged)
            row("b.zip").requestFocus()

            press(KeyEvent.KEYCODE_BUTTON_A)

            compose.onNodeWithText("damaged", substring = true).assertIsDisplayed()
            // The pane holds the focus as a whole, which no node shows: Up goes on to what is above it from there.
            press(KeyEvent.KEYCODE_DPAD_UP)
            compose.onNode(isFocused() and hasAnyAncestor(places)).assertDoesNotExist()
            compose.onNode(isFocused()).assertExists()
            press(KeyEvent.KEYCODE_BUTTON_B)
            row("b.zip").assertIsFocused()
            press(KeyEvent.KEYCODE_BUTTON_SELECT)
        }
    }
}
