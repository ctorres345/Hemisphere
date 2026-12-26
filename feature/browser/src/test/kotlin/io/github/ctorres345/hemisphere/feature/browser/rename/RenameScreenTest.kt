package io.github.ctorres345.hemisphere.feature.browser.rename

import android.text.InputType
import android.view.inputmethod.EditorInfo
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.input.InputMode.Companion.Keyboard
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.InputMode
import io.github.ctorres345.hemisphere.core.designsystem.LocalInputMode
import io.github.ctorres345.hemisphere.core.domain.files.FolderLock
import io.github.ctorres345.hemisphere.core.fs.testing.file
import io.github.ctorres345.hemisphere.core.fs.testing.folder
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.Listing
import io.github.ctorres345.hemisphere.core.model.PaneLayout
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.feature.browser.BrowserIntent
import io.github.ctorres345.hemisphere.feature.browser.BrowserResult
import io.github.ctorres345.hemisphere.feature.browser.BrowserScreen
import io.github.ctorres345.hemisphere.feature.browser.BrowserUiState
import io.github.ctorres345.hemisphere.feature.browser.ShellState
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneId
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneIntent
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneResult
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneState
import io.github.ctorres345.hemisphere.feature.browser.pane.TabState
import io.github.ctorres345.hemisphere.feature.browser.reduce
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/** The More menu, the name dialog and the row it leads to, on screen. */
@OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class)
@RunWith(RobolectricTestRunner::class)
// Robolectric needs Java 21 for API 35 and up; the build runs on JDK 17 (ADR 0003).
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-hdpi")
class RenameScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val root = FsPath.root(VolumeId("v"))
    private val names = mutableListOf<NameIntent>()
    private var state by mutableStateOf(BrowserUiState())

    private fun show(
        layout: PaneLayout = PaneLayout.Single,
        mode: InputMode = InputMode.Touch,
        entries: List<Entry> = listOf(file("a.txt"), file("b.txt")),
        lock: FolderLock = FolderLock.NONE,
    ) {
        val left = TabState(listOf(root), listing = Listing(entries, complete = true), lock = lock)
        val right = TabState(listOf(root.child("Right")), listing = Listing(listOf(file("r.txt")), complete = true))
        state =
            BrowserUiState(
                shell = ShellState(layout = layout),
                panes = mapOf(PaneId.Left to PaneState(listOf(left)), PaneId.Right to PaneState(listOf(right))),
            )
        compose.setContent {
            CompositionLocalProvider(LocalInputMode provides mode) {
                val modes = LocalInputModeManager.current
                LaunchedEffect(modes) { if (mode.showsFocus) modes.requestInputMode(Keyboard) }
                HemisphereTheme { BrowserScreen(state = state, onIntent = ::recordAndReduce) }
            }
        }
        compose.waitForIdle()
    }

    private fun recordAndReduce(intent: BrowserIntent) {
        when (intent) {
            is BrowserIntent.Activate -> {
                apply(BrowserResult.Activated(intent.pane))
            }

            is BrowserIntent.Naming -> {
                names += intent.intent
                when (val naming = intent.intent) {
                    is NameIntent.Edit -> {
                        apply(BrowserResult.Naming(NameResult.Edited(naming.name)))
                    }

                    NameIntent.Dismiss -> {
                        apply(BrowserResult.Naming(NameResult.Closed))
                    }

                    NameIntent.Confirm -> {}
                }
            }

            is BrowserIntent.Pane -> {
                when (val inPane = intent.intent) {
                    is PaneIntent.NewEntry -> {
                        open(intent.pane, entry = null, name = inPane.suggestion, creates = inPane.kind)
                    }

                    is PaneIntent.Act -> {
                        inPane.entry?.let { open(intent.pane, it) }
                    }

                    is PaneIntent.Revealed -> {
                        apply(BrowserResult.Pane(intent.pane, PaneResult.Revealed(inPane.name)))
                    }

                    else -> {}
                }
            }

            else -> {}
        }
    }

    private fun apply(result: BrowserResult) {
        state = reduce(state, result)
    }

    private fun tabOf(pane: PaneId) = state.panes.getValue(pane).tab

    private fun open(
        pane: PaneId,
        entry: Entry?,
        name: String = entry?.name.orEmpty(),
        creates: Entry.Kind = Entry.Kind.Folder,
    ) {
        val dialog = NameDialog(pane, tabOf(pane).folder, entry, name, creates = creates)
        apply(BrowserResult.Naming(NameResult.Opened(dialog)))
    }

    private fun openAndWait(
        entry: Entry?,
        name: String = entry?.name.orEmpty(),
        pane: PaneId = PaneId.Left,
    ) {
        open(pane, entry, name)
        compose.waitForIdle()
    }

    private fun finishJobAndRelist(
        pane: PaneId,
        entries: List<Entry>,
    ) {
        apply(BrowserResult.Naming(NameResult.Queued(state.naming?.name.orEmpty())))
        compose.waitForIdle()
        val listing = Listing(entries, complete = true)
        apply(BrowserResult.Pane(pane, PaneResult.ListingChanged(tabOf(pane).folder, listing)))
        compose.waitForIdle()
    }

    /** HEM-123: what the keyboard is asked for, as Android gives it to the keyboard app. */
    @Test
    fun `the name field asks the keyboard neither to correct nor to capitalize, in Rename and New folder`() {
        show()
        listOf(file("a.txt"), null).forEach { entry ->
            openAndWait(entry, name = "a.txt")
            field.requestFocus()
            compose.waitForIdle()

            val asked = EditorInfo()
            val dialog = checkNotNull(ShadowDialog.getLatestDialog()?.window).decorView
            compose.runOnIdle { checkNotNull(dialog.findFocus()?.onCreateInputConnection(asked)) }

            val helps =
                InputType.TYPE_TEXT_FLAG_AUTO_CORRECT or
                    InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or
                    InputType.TYPE_TEXT_FLAG_CAP_WORDS or
                    InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            assertEquals(0, asked.inputType and helps)
            assertEquals(InputType.TYPE_CLASS_TEXT, asked.inputType and InputType.TYPE_MASK_CLASS)
            apply(BrowserResult.Naming(NameResult.Closed))
            compose.waitForIdle()
        }
    }

    private val field get() = compose.onNode(hasSetTextAction())

    private fun button(text: String) = compose.onNode(hasText(text) and hasClickAction())

    @Test
    fun `New folder in the More menu opens the dialog with a name filled in`() {
        show()
        compose.onNodeWithContentDescription("More actions").performClick()
        button("New folder").performClick()

        field.assertTextEquals("New folder").assertIsFocused()
        button("Create").assertIsEnabled().performClick()

        assertEquals(NameIntent.Confirm, names.last())
    }

    @Test
    fun `New file in the More menu opens the dialog, where typing keeps the extension filled in`() {
        show()
        compose.onNodeWithContentDescription("More actions").performClick()
        button("New file").performClick()
        compose.onNode(hasText("New file") and !hasClickAction()).assertIsDisplayed()
        field.assertTextEquals("New file.txt").assertIsFocused()

        field.performTextInput("notes")

        field.assertTextEquals("notes.txt")
        button("Create").assertIsEnabled()
    }

    @Test
    fun `in Dual each pane has its own More menu`() {
        show(PaneLayout.Dual)
        compose.onAllNodesWithContentDescription("More actions")[1].performClick()
        button("New folder").performClick()

        assertEquals(PaneId.Right to root.child("Right"), state.naming?.let { it.pane to it.folder })
    }

    @Test
    fun `a folder Android keeps private has no More menu`() {
        show(lock = FolderLock(locked = true))

        compose.onNodeWithContentDescription("More actions").assertDoesNotExist()
    }

    @Test
    fun `typing replaces a file's base name and keeps its extension`() {
        show()
        openAndWait(file("a.tar.gz"))

        field.performTextInput("b")

        field.assertTextEquals("b.gz")
        assertEquals("b.gz", state.naming?.name)
    }

    @Test
    fun `typing replaces the whole name of a folder, and of a file that starts with its only dot`() {
        show()
        for (entry in listOf(folder("v1.2"), file(".nomedia"))) {
            openAndWait(entry)
            field.performTextInput("b")
            field.assertTextEquals("b")
            button("Cancel").performClick()
        }
        assertNull(state.naming)
    }

    @Test
    fun `a problem shows as the user types and turns the button off`() {
        show()
        openAndWait(file("a.txt"))

        field.performTextReplacement("b.txt")
        compose.onNodeWithText("This name is already used in this folder.").assertIsDisplayed()
        button("Rename").assertIsNotEnabled()

        field.performTextReplacement("c.txt")
        compose.onNodeWithText("This name is already used in this folder.").assertDoesNotExist()
        button("Rename").assertIsEnabled()
    }

    @Test
    fun `typed text comes back after a rotation, but not in a later dialog`() {
        val tester = StateRestorationTester(compose)
        val tab = TabState(listOf(root), listing = Listing(emptyList(), complete = true))
        state = BrowserUiState(panes = mapOf(PaneId.Left to PaneState(listOf(tab))))
        open(PaneId.Left, entry = null, name = "New folder")
        tester.setContent { HemisphereTheme { NameDialogHost(state, ::recordAndReduce) } }
        field.performTextReplacement("Saves")

        tester.emulateSavedInstanceStateRestore()
        field.assertTextEquals("Saves")

        open(PaneId.Left, entry = null, name = "New folder")
        tester.emulateSavedInstanceStateRestore()
        field.assertTextEquals("New folder")
    }

    @Test
    fun `a refused try shows why and can be tried again`() {
        show()
        openAndWait(file("a.txt"))

        apply(BrowserResult.Naming(NameResult.Refused(NameProblem.InUse)))

        compose.onNodeWithText("In use by a job. Try again when it finishes.").assertIsDisplayed()
        button("Rename").assertIsEnabled()
    }

    @Test
    fun `Done on the keyboard confirms`() {
        show()
        openAndWait(entry = null, name = "Saves")

        field.performImeAction()

        assertEquals(listOf<NameIntent>(NameIntent.Confirm), names)
    }

    @Test
    fun `the D-pad goes from the name to the buttons and back`() {
        show(mode = InputMode.Gamepad)
        openAndWait(entry = null, name = "Saves")
        field.assertIsFocused()

        field.performKeyInput { pressKey(Key.DirectionDown) }
        compose.waitForIdle()
        button("Create").assertIsFocused()

        button("Create").performKeyInput { pressKey(Key.DirectionUp) }
        compose.waitForIdle()
        field.assertIsFocused()
    }

    @Test
    fun `the D-pad goes from the name to Cancel while Create is off`() {
        show(mode = InputMode.Gamepad)
        openAndWait(entry = null, name = "Saves")
        field.performTextReplacement("")

        field.performKeyInput { pressKey(Key.DirectionDown) }
        compose.waitForIdle()
        button("Cancel").assertIsFocused()
    }

    @Test
    fun `focus stays in the dialog when another app takes the name`() {
        show(mode = InputMode.Gamepad)
        openAndWait(entry = null, name = "Saves")
        field.performKeyInput { pressKey(Key.DirectionDown) }
        compose.waitForIdle()

        val listing = Listing(listOf(folder("Saves")), complete = true)
        apply(BrowserResult.Pane(PaneId.Left, PaneResult.ListingChanged(root, listing)))
        compose.waitForIdle()

        button("Create").assertIsNotEnabled()
        field.assertIsFocused()
    }

    @Test
    @Config(qualifiers = "w480dp-h160dp-land-hdpi")
    fun `the buttons can be scrolled to when the window is short`() {
        show()
        openAndWait(entry = null, name = "Saves")

        button("Create").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `cancelling gives focus back to the row`() {
        show(mode = InputMode.Gamepad)
        compose.onNodeWithText("b.txt").requestFocus()
        openAndWait(file("b.txt"))

        button("Cancel").performClick()
        compose.waitForIdle()

        compose.onNodeWithText("b.txt").assertIsFocused()
    }

    @Test
    fun `a new folder has focus once it is listed`() {
        show(mode = InputMode.Gamepad)
        compose.onNodeWithText("b.txt").requestFocus()
        openAndWait(entry = null, name = "Saves")

        finishJobAndRelist(PaneId.Left, listOf(folder("Saves"), file("a.txt"), file("b.txt")))

        compose.onNodeWithText("Saves").assertIsFocused()
        assertNull(tabOf(PaneId.Left).reveal)
    }

    @Test
    fun `a new folder in an empty right pane has focus and keeps that pane active`() {
        show(PaneLayout.Dual, InputMode.Gamepad)
        compose.onNodeWithText("r.txt").requestFocus()
        val right = tabOf(PaneId.Right).folder
        apply(
            BrowserResult.Pane(
                PaneId.Right,
                PaneResult.ListingChanged(right, Listing(emptyList(), complete = true)),
            ),
        )
        compose.waitForIdle()
        openAndWait(entry = null, name = "Saves", pane = PaneId.Right)

        finishJobAndRelist(PaneId.Right, listOf(folder("Saves")))

        compose.onNodeWithText("Saves").assertIsFocused()
        assertEquals(PaneId.Right, state.shell.activePane)
    }

    @Test
    fun `a renamed row keeps focus under its new name, in the right pane too`() {
        show(PaneLayout.Dual, InputMode.Gamepad)
        compose.onNodeWithText("r.txt").requestFocus()
        openAndWait(file("r.txt"), name = "z.txt", pane = PaneId.Right)

        finishJobAndRelist(PaneId.Right, listOf(file("s.txt"), file("z.txt")))

        compose.onNodeWithText("z.txt").assertIsFocused()
        assertEquals(PaneId.Right, state.shell.activePane)
    }

    @Test
    fun `with touch the list scrolls to a new folder far down`() {
        val files = List(60) { folder("a$it") }
        show(entries = files)
        openAndWait(entry = null, name = "z")

        finishJobAndRelist(PaneId.Left, files + folder("z"))

        compose.onNodeWithText("z").assertIsDisplayed()
    }

    @Test
    fun `a new folder in a pane the user has left takes no focus`() {
        show(PaneLayout.Dual, InputMode.Gamepad)
        compose.onNodeWithText("b.txt").requestFocus()
        openAndWait(entry = null, name = "Saves")
        apply(BrowserResult.Naming(NameResult.Queued(state.naming?.name.orEmpty())))
        compose.waitForIdle()
        compose.onNodeWithText("r.txt").requestFocus()
        compose.waitForIdle()

        val listing = Listing(listOf(folder("Saves"), file("a.txt"), file("b.txt")), complete = true)
        apply(BrowserResult.Pane(PaneId.Left, PaneResult.ListingChanged(root, listing)))
        compose.waitForIdle()

        compose.onNodeWithText("r.txt").assertIsFocused()
        assertEquals(PaneId.Right, state.shell.activePane)
        assertNull(tabOf(PaneId.Left).reveal)
    }
}
