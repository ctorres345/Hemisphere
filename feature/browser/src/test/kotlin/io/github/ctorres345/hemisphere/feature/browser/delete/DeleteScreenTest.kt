package io.github.ctorres345.hemisphere.feature.browser.delete

import android.view.View
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.input.InputMode.Companion.Keyboard
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.test.platform.app.InstrumentationRegistry
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.InputMode
import io.github.ctorres345.hemisphere.core.designsystem.LocalInputMode
import io.github.ctorres345.hemisphere.core.fs.testing.file
import io.github.ctorres345.hemisphere.core.fs.testing.folder
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobRequest
import io.github.ctorres345.hemisphere.feature.browser.BrowserIntent
import io.github.ctorres345.hemisphere.feature.browser.BrowserScreen
import io.github.ctorres345.hemisphere.feature.browser.BrowserViewModel
import io.github.ctorres345.hemisphere.feature.browser.BrowserViewModelFixture
import io.github.ctorres345.hemisphere.feature.browser.locatedIn
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Delete, its message and its danger dialog on screen, with touch and with a D-pad. */
@OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = PHONE)
class DeleteScreenTest : BrowserViewModelFixture() {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var view: View

    @Before
    fun fillHome() {
        provider.addFolder(home, folder("ROMs"), file("a.txt", size = 1_000), file("b.txt", size = 500))
    }

    private var recreations by mutableIntStateOf(0)

    private fun show(mode: InputMode = InputMode.Touch): BrowserViewModel {
        // For every window: in touch mode the dialog's buttons take no focus.
        InstrumentationRegistry.getInstrumentation().setInTouchMode(mode == InputMode.Touch)
        val viewModel = viewModel()
        compose.setContent {
            view = LocalView.current
            CompositionLocalProvider(LocalInputMode provides mode) {
                val modes = LocalInputModeManager.current
                LaunchedEffect(modes) { if (mode.showsFocus) modes.requestInputMode(Keyboard) }
                HemisphereTheme {
                    val state by viewModel.state.collectAsState()
                    key(recreations) { BrowserScreen(state = state, onIntent = viewModel::onIntent) }
                }
            }
        }
        compose.waitForIdle()
        return viewModel
    }

    private fun button(text: String) = compose.onNode(hasText(text) and hasClickAction())

    private fun longPress(name: String) {
        button(name).performSemanticsAction(SemanticsActions.OnLongClick)
        compose.waitForIdle()
    }

    private fun press(key: Key) {
        compose.onAllNodes(isRoot()).onLast().performKeyInput { pressKey(key) }
        compose.waitForIdle()
    }

    /** What Android does outside touch mode when the focused view loses its focus. */
    private fun returnFocus() {
        compose.runOnIdle { if (!view.hasFocus()) view.requestFocus(View.FOCUS_DOWN) }
        compose.waitForIdle()
    }

    @Test
    fun `Delete says how many went to Trash, and Undo queues the undo`() {
        show()
        longPress("a.txt")
        button("Delete").performClick()
        compose.onNodeWithText("1 item moved to Trash").assertIsDisplayed()

        button("Undo").performClick()
        compose.waitForIdle()

        assertEquals(listOf(JobKind.Trash, JobKind.Undo), jobs.enqueued.map { it.kind })
        compose.onNodeWithText("Undoing the delete").assertIsDisplayed()
    }

    @Test
    fun `Undo is still offered after a rotation makes the screen anew`() {
        show()
        longPress("a.txt")
        button("Delete").performClick()

        compose.runOnIdle { recreations++ }
        compose.waitForIdle()
        button("Undo").performClick()
        compose.waitForIdle()

        assertEquals(listOf(JobKind.Trash, JobKind.Undo), jobs.enqueued.map { it.kind })
    }

    @Test
    fun `once Trash was opened, the message with Undo does not come back`() {
        show()
        longPress("a.txt")
        button("Delete").performClick()
        compose.onNodeWithContentDescription("Places").performClick()
        button("Trash").performClick()

        compose.runOnIdle { recreations++ }
        compose.waitForIdle()

        compose.onNodeWithText("1 item moved to Trash").assertDoesNotExist()
        button("Undo").assertDoesNotExist()
        assertEquals(listOf(JobKind.Trash), jobs.enqueued.map { it.kind })
    }

    @Test
    fun `the message outlasts one without a button, then goes`() {
        compose.mainClock.autoAdvance = false
        show()
        compose.mainClock.advanceTimeBy(SETTLE)
        button("a.txt").performSemanticsAction(SemanticsActions.OnLongClick)
        compose.mainClock.advanceTimeBy(SETTLE)
        button("Delete").performClick()
        compose.mainClock.advanceTimeBy(PAST_SHORT_MESSAGE)
        button("Undo").assertIsDisplayed()

        compose.mainClock.advanceTimeBy(LONG_MESSAGE)
        button("Undo").assertDoesNotExist()
    }

    @Test
    fun `Delete forever in More says what goes, and deletes only on yes`() {
        show()
        longPress("a.txt")
        button("b.txt").performClick()
        button("More").performClick()
        button("Delete forever").performClick()
        val text = "2 items (1.5 kB) will be deleted forever. This can't be undone."
        compose.onNodeWithText(text).assertIsDisplayed()

        button("Cancel").performClick()
        compose.onNodeWithText(text).assertDoesNotExist()
        assertTrue(jobs.enqueued.isEmpty())

        button("More").performClick()
        button("Delete forever").performClick()
        button("Delete forever").performClick()
        compose.waitForIdle()
        val paths = listOf(home.child("a.txt"), home.child("b.txt"))
        assertEquals(listOf(JobRequest(JobKind.Delete, paths)), jobs.enqueued)
        compose.onNodeWithText("Deleting 2 items forever").assertIsDisplayed()
    }

    @Test
    fun `the dialog does not count the size of folders`() {
        show()
        longPress("ROMs")
        button("a.txt").performClick()
        button("More").performClick()
        button("Delete forever").performClick()

        val text = "2 items (1.0 kB, not counting folders) will be deleted forever. This can't be undone."
        compose.onNodeWithText(text).assertIsDisplayed()
    }

    @Test
    fun `the dialog leaves the size out when a file's is not known`() {
        val entries = listOf(Entry("a.txt", Entry.Kind.File), file("b.txt", size = 500))
        val dialog = DeleteDialog(Deletion(PaneId.Left, home, entries.locatedIn(home)))
        compose.setContent { BasicText(dialog.text()) }

        compose.onNodeWithText("2 items will be deleted forever. This can't be undone.").assertIsDisplayed()
    }

    @Test
    fun `with the D-pad the dialog starts on Cancel, and Cancel gives focus back to More`() {
        show(InputMode.Gamepad)
        longPress("a.txt")
        button("Copy").requestFocus()
        repeat(4) { press(Key.DirectionRight) }
        button("More").assertIsFocused()

        press(Key.DirectionCenter)
        repeat(2) { press(Key.DirectionDown) }
        button("Delete forever").assertIsFocused()
        press(Key.DirectionCenter)
        button("Cancel").assertIsFocused()
        press(Key.DirectionCenter)

        assertTrue(jobs.enqueued.isEmpty())
        button("More").assertIsFocused()
    }

    @Test
    fun `the D-pad reaches Undo below the last row, and leaves it for the rows`() {
        show(InputMode.Gamepad)
        longPress("a.txt")
        button("Delete").requestFocus()
        press(Key.DirectionCenter)
        returnFocus()

        button("b.txt").requestFocus()
        press(Key.DirectionDown)
        button("Undo").assertIsFocused()
        press(Key.DirectionUp)
        button("ROMs").assertIsFocused()
        button("Undo").requestFocus()
        press(Key.DirectionCenter)
        returnFocus()

        assertEquals(JobKind.Undo, jobs.enqueued.last().kind)
        button("ROMs").assertIsFocused()
    }

    @Test
    @Config(qualifiers = HANDHELD)
    fun `in Dual, Delete forever is in the pane header's More`() {
        val viewModel = show()
        viewModel.onIntent(BrowserIntent.WindowChanged(handheld))
        compose.waitForIdle()
        compose
            .onAllNodes(hasText("a.txt") and hasClickAction())
            .onLast()
            .performTouchInput { longClick() }
        compose.waitForIdle()

        compose.onNodeWithContentDescription("More").performClick()
        button("Delete forever").performClick()

        compose.onNodeWithText("Delete forever?").assertIsDisplayed()
    }
}

private const val PHONE = "w411dp-h914dp-port-420dpi"
private const val HANDHELD = "w960dp-h540dp-land-hdpi"
private const val SETTLE = 1_000L

private const val PAST_SHORT_MESSAGE = 6_000L
private const val LONG_MESSAGE = 6_000L
