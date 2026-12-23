package io.github.ctorres345.hemisphere.feature.browser.clipboard

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.input.InputMode.Companion.Keyboard
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.text.TextLayoutResult
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.InputMode
import io.github.ctorres345.hemisphere.core.designsystem.LocalInputMode
import io.github.ctorres345.hemisphere.core.fs.testing.file
import io.github.ctorres345.hemisphere.core.fs.testing.folder
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.LayoutPin
import io.github.ctorres345.hemisphere.core.model.Orientation
import io.github.ctorres345.hemisphere.feature.browser.BrowserScreen
import io.github.ctorres345.hemisphere.feature.browser.BrowserViewModel
import io.github.ctorres345.hemisphere.feature.browser.BrowserViewModelFixture
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneIntent
import io.github.ctorres345.hemisphere.feature.browser.selection.SelectionAction
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The clipboard tray and its messages on screen, with touch and with a D-pad. */
@OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class)
@RunWith(RobolectricTestRunner::class)
// Robolectric needs Java 21 for API 35 and up; the build runs on JDK 17 (ADR 0003).
@Config(sdk = [34], qualifiers = "w411dp-h914dp-port-420dpi")
class ClipboardScreenTest : BrowserViewModelFixture() {
    @get:Rule
    val compose = createComposeRule()

    private val a = file("a.txt", size = 1_000)

    @Before
    fun fillHome() {
        provider.addFolder(home, folder("Android"), folder("Empty"), folder("ROMs"), a)
        provider.addFolder(home.child("Android"), folder("data"))
        provider.addFolder(home.child("Empty"))
        provider.addFolder(home.child("ROMs"), file("r.gba"))
    }

    private fun show(mode: InputMode = InputMode.Touch): BrowserViewModel {
        val viewModel = viewModel()
        compose.setContent {
            CompositionLocalProvider(LocalInputMode provides mode) {
                val modes = LocalInputModeManager.current
                LaunchedEffect(modes) { if (mode.showsFocus) modes.requestInputMode(Keyboard) }
                HemisphereTheme {
                    val state by viewModel.state.collectAsState()
                    BrowserScreen(state = state, onIntent = viewModel::onIntent)
                }
            }
        }
        compose.waitForIdle()
        return viewModel
    }

    private fun BrowserViewModel.copy(entry: Entry) {
        send(PaneIntent.Act(SelectionAction.Copy, from = tab.folder, entry = entry))
        compose.waitForIdle()
    }

    private fun BrowserViewModel.openAndWait(name: String) {
        open(name)
        compose.waitForIdle()
    }

    private fun press(key: Key) {
        compose.onNode(isFocused()).performKeyInput { pressKey(key) }
        compose.waitForIdle()
    }

    private fun button(text: String) = compose.onNode(hasText(text) and hasClickAction())

    private val clear get() = compose.onNodeWithContentDescription("Clear clipboard")

    @Test
    fun `the tray says what is on it, and Paste here sends it to the open folder`() {
        val viewModel = show()
        viewModel.copy(a)
        compose.onNodeWithText("1 item · Copy").assertIsDisplayed()
        compose.onNodeWithText("1 item on the clipboard. Go to a folder and paste.").assertIsDisplayed()

        viewModel.openAndWait("ROMs")
        button("Paste here").performClick()
        compose.waitForIdle()

        assertEquals(home.child("ROMs"), jobs.enqueued.single().destination)
        button("Paste here").assertDoesNotExist()
        compose.onNodeWithText("Copying 1 item to ROMs").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp-port-xhdpi")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `a narrow phone still shows whether the items are copied or moved`() {
        show().copy(a)

        val layouts = mutableListOf<TextLayoutResult>()
        val title = compose.onNodeWithText("1 item · Copy", useUnmergedTree = true)
        title.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }

        assertFalse(layouts.single().hasVisualOverflow)
    }

    @Test
    fun `Clear takes the tray away`() {
        show().copy(a)

        clear.performClick()
        compose.waitForIdle()

        clear.assertDoesNotExist()
    }

    @Test
    fun `the action bar covers the tray while selecting`() {
        val viewModel = show()
        viewModel.copy(a)

        viewModel.send(PaneIntent.LongPress(a, from = home))
        compose.waitForIdle()
        clear.assertDoesNotExist()

        viewModel.send(PaneIntent.Back)
        compose.waitForIdle()
        clear.assertIsDisplayed()
    }

    @Test
    fun `a folder Android keeps private has no Paste here`() {
        val viewModel = show()
        viewModel.copy(a)
        viewModel.openAndWait("Android")
        viewModel.openAndWait("data")

        button("Paste here").assertDoesNotExist()
        clear.assertIsDisplayed()
    }

    @Test
    fun `the tray is away in Dual and back in Single`() {
        val viewModel = show()
        viewModel.copy(a)

        runBlocking { settings.setLayoutPin(Orientation.Portrait, LayoutPin.Dual) }
        compose.waitForIdle()
        clear.assertDoesNotExist()

        runBlocking { settings.setLayoutPin(Orientation.Portrait, LayoutPin.Single) }
        compose.waitForIdle()
        clear.assertIsDisplayed()
    }

    @Test
    fun `the D-pad goes from the last row to the tray and back`() {
        show(InputMode.Gamepad).copy(a)
        compose.onNode(hasText("a.txt") and hasClickAction()).requestFocus()

        press(Key.DirectionDown)
        button("Paste here").assertIsFocused()
        press(Key.DirectionRight)
        clear.assertIsFocused()
        press(Key.DirectionLeft)
        button("Paste here").assertIsFocused()
        press(Key.DirectionUp)
        compose.onNode(hasText("a.txt") and hasClickAction()).assertIsFocused()
    }

    @Test
    fun `after a paste with the D-pad focus is on a row`() {
        val viewModel = show(InputMode.Gamepad)
        viewModel.copy(a)
        viewModel.openAndWait("ROMs")
        compose.onNode(hasText("r.gba") and hasClickAction()).requestFocus()
        press(Key.DirectionDown)

        press(Key.Enter)

        assertEquals(1, jobs.enqueued.size)
        compose.onNode(hasText("r.gba") and hasClickAction()).assertIsFocused()
    }

    @Test
    fun `the D-pad reaches the tray in an empty folder`() {
        val viewModel = show(InputMode.Gamepad)
        viewModel.copy(a)
        viewModel.openAndWait("Empty")
        compose.onNodeWithContentDescription("Places").requestFocus()

        press(Key.DirectionDown)
        press(Key.DirectionDown)
        button("Paste here").assertIsFocused()
        press(Key.Enter)

        assertEquals(home.child("Empty"), jobs.enqueued.single().destination)
    }
}
