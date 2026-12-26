package io.github.ctorres345.hemisphere.feature.browser.password

import android.view.KeyEvent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.requestFocus
import io.github.ctorres345.hemisphere.core.designsystem.InputMode
import io.github.ctorres345.hemisphere.core.fs.testing.file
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

/** The password dialog on screen, by touch and with a gamepad (HEM-135). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
// Robolectric needs Java 21 for API 35 and up; the build runs on JDK 17 (ADR 0003).
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-hdpi")
class PasswordScreenTest : GamepadScreenFixture() {
    private val zip = home.child("b.zip")

    @Before
    fun addArchive() {
        provider.addFolder(home, *files("a.txt", "b.zip"))
        provider.addFolder(zip.insideArchive(), file("read.me"))
        volumes.locked[zip] = "secret"
    }

    private val field get() = compose.onNode(hasSetTextAction())

    private fun shownText() =
        field
            .fetchSemanticsNode()
            .config
            .getOrNull(SemanticsProperties.EditableText)
            ?.text

    @Test
    fun `a gamepad goes through the dialog, and lands on the first file inside`() {
        show()
        row("b.zip").requestFocus()
        press(KeyEvent.KEYCODE_BUTTON_A)
        field.assertIsFocused()
        compose.onNodeWithText("“b.zip” is locked with a password.").assertIsDisplayed()
        compose.onNodeWithText("Unlock").assertIsNotEnabled()

        field.performTextInput("secret")
        pressInPopup(Key.DirectionDown)
        compose.onNodeWithText("Show password").assertIsFocused()
        pressInPopup(Key.DirectionDown)
        pressInPopup(Key.DirectionRight)
        compose.onNodeWithText("Unlock").assertIsFocused()
        pressInPopup(Key.DirectionCenter)

        assertEquals(zip.insideArchive(), viewModel.tab.folder)
        row("read.me").assertIsFocused()
    }

    @Test
    fun `B closes the dialog, and Enter password in the pane opens it again`() {
        show()
        row("b.zip").requestFocus()
        press(KeyEvent.KEYCODE_BUTTON_A)
        pressInPopup(Key.Back)
        compose.onNodeWithText("This archive is locked with a password.").assertIsDisplayed()

        compose.onNodeWithText("Enter password").assertIsFocused()
        press(KeyEvent.KEYCODE_BUTTON_A)
        field.assertIsFocused()
    }

    @Test
    @Config(qualifiers = "w411dp-h914dp-port-hdpi")
    fun `by touch the text can be shown and hidden, and a wrong password says so and can be typed again`() {
        mode = InputMode.Touch
        show()
        row("b.zip").performClick()
        settle()

        field.performTextInput("secre")
        assertEquals("•••••", shownText())
        compose.onNodeWithText("Show password").performClick()
        assertEquals("secre", shownText())
        compose.onNodeWithText("Show password").performClick()
        assertEquals("•••••", shownText())

        field.performImeAction()
        settle()
        compose.onNodeWithText("That password doesn't open it.", substring = true).assertIsDisplayed()
        field.performTextInput("t")
        compose.onNodeWithText("Unlock").performClick()
        settle()
        row("read.me").assertIsDisplayed()
    }

    @Test
    fun `a locked rar says that it cannot be opened, and asks for nothing`() {
        provider.addFolder(home, *files("a.txt", "c.rar"))
        provider.failNext(home.child("c.rar").insideArchive(), FsError.PasswordNotSupported)
        show()
        row("c.rar").requestFocus()
        press(KeyEvent.KEYCODE_BUTTON_A)

        compose.onNodeWithText("Hemisphere can't open locked rar files.", substring = true).assertIsDisplayed()
        field.assertDoesNotExist()
        compose.onNodeWithText("Enter password").assertDoesNotExist()
    }
}
