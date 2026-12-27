package io.github.ctorres345.hemisphere.feature.editor

import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.input.InputMode.Companion.Keyboard
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.platform.app.InstrumentationRegistry
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.InputMode
import io.github.ctorres345.hemisphere.core.designsystem.LocalInputMode
import io.github.ctorres345.hemisphere.core.domain.text.ReadOnlyReason
import io.github.ctorres345.hemisphere.core.domain.text.TextMatches
import io.github.ctorres345.hemisphere.core.input.GamepadAction
import io.github.ctorres345.hemisphere.core.input.GamepadActions
import io.github.ctorres345.hemisphere.core.input.LocalGamepadActions
import io.github.ctorres345.hemisphere.core.model.FileVersion
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.LineEnding
import io.github.ctorres345.hemisphere.core.model.TextDraft
import io.github.ctorres345.hemisphere.core.model.TextEncoding
import io.github.ctorres345.hemisphere.core.model.TextFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** What the user sees, types and lands on with a gamepad, on the real text view. */
@OptIn(ExperimentalComposeUiApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-hdpi")
class EditorScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private var state by mutableStateOf(EditorSamples.opened("one\ntwo\nthree"))
    private val intents = mutableListOf<EditorIntent>()
    private val gamepad = GamepadActions()

    private fun show(
        shown: EditorUiState = state,
        mode: InputMode = InputMode.Gamepad,
    ): StateRestorationTester {
        state = shown
        // A dialog is a window of its own, which starts in Android's mode.
        InstrumentationRegistry.getInstrumentation().setInTouchMode(!mode.showsFocus)
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            CompositionLocalProvider(LocalInputMode provides mode, LocalGamepadActions provides gamepad) {
                val modes = LocalInputModeManager.current
                LaunchedEffect(modes) { if (mode.showsFocus) modes.requestInputMode(Keyboard) }
                HemisphereTheme { EditorScreen(state, ::recordAndReduce) }
            }
        }
        compose.waitForIdle()
        return restoration
    }

    /** The parts of the ViewModel that need no file. */
    private fun recordAndReduce(intent: EditorIntent) {
        intents += intent
        val result =
            when (intent) {
                is EditorIntent.Edit -> EditorResult.Edited(intent.change, intent.revision)
                EditorIntent.Undo -> EditorResult.Undone
                EditorIntent.Redo -> EditorResult.Redone
                is EditorIntent.Find -> find(intent.intent)
                is EditorIntent.MessageShown -> EditorResult.MessageCleared(intent.id)
                else -> return
            }
        state = reduce(state, result)
        val typed = (intent as? EditorIntent.Find)?.intent as? FindIntent.Type ?: return
        val text = state.document?.text.orEmpty()
        val starts = Regex(Regex.escape(typed.query)).findAll(text).map { it.range.first }.toList()
        state = reduce(state, EditorResult.Find(FindResult.Found(text, typed.query, TextMatches(starts), jump = true)))
    }

    private fun find(intent: FindIntent) =
        EditorResult.Find(
            when (intent) {
                is FindIntent.Open -> FindResult.Opened(intent.cursor)
                is FindIntent.Type -> FindResult.Typed(intent.query)
                FindIntent.Next -> FindResult.Moved(1)
                FindIntent.Previous -> FindResult.Moved(-1)
                FindIntent.Close -> FindResult.Closed
            },
        )

    private fun textView(): EditorTextView =
        checkNotNull(
            compose.activity.window.decorView
                .find(),
        )

    private fun View.find(): EditorTextView? =
        when (this) {
            is EditorTextView -> this
            is ViewGroup -> (0 until childCount).firstNotNullOfOrNull { getChildAt(it).find() }
            else -> null
        }

    private fun press(
        vararg keys: Int,
        meta: Int = 0,
    ) = keys.forEach { key ->
        compose.runOnUiThread {
            compose.activity.dispatchKeyEvent(KeyEvent(0, 0, KeyEvent.ACTION_DOWN, key, 0, meta))
            compose.activity.dispatchKeyEvent(KeyEvent(0, 0, KeyEvent.ACTION_UP, key, 0, meta))
        }
        compose.waitForIdle()
    }

    private fun assertInStatusLine(text: String) =
        compose.onNodeWithText(text, useUnmergedTree = true).assertIsDisplayed()

    private fun button(label: String) = compose.onNodeWithContentDescription(label)

    private fun type(text: String) {
        compose.runOnUiThread { textView().run { getText().insert(selectionStart, text) } }
        compose.waitForIdle()
    }

    @Test
    fun `the D-pad moves the cursor and never leaves the text at its other ends`() {
        show()
        val view = textView()
        assertTrue(view.isFocused)
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        assertEquals(0, view.selectionStart)
        assertTrue(view.isFocused)
        press(KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_DOWN)
        assertEquals(5, view.selectionStart)
        repeat(8) { press(KeyEvent.KEYCODE_DPAD_DOWN) }
        repeat(8) { press(KeyEvent.KEYCODE_DPAD_RIGHT) }
        assertEquals(view.text.length, view.selectionStart)
        assertTrue(view.isFocused)
    }

    @Test
    fun `Up from the first line goes to the buttons, which are all in reach, and Down comes back`() {
        show()
        type("x")
        press(KeyEvent.KEYCODE_DPAD_UP)
        button("Save").assertIsFocused()
        for (label in listOf("Redo", "Undo", "Find", "Back")) {
            press(KeyEvent.KEYCODE_DPAD_LEFT)
            button(label).assertIsFocused()
        }
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        assertTrue(textView().isFocused)
    }

    @Test
    fun `the menu button goes to Save from anywhere in the text`() {
        show()
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.runOnUiThread { assertTrue(gamepad.dispatch(GamepadAction.Menu)) }
        compose.waitForIdle()
        button("Save").assertIsFocused()
        type("x")
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(EditorIntent.Save, intents.last())
    }

    @Test
    fun `typing reaches the state, and undo shows in the text with the focus still on its button`() {
        show()
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        type("X")
        assertEquals("one\nXtwo\nthree", state.document?.text)
        listOf("UTF-8", "LF", "Not saved").forEach(::assertInStatusLine)

        press(KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_UP)
        press(KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals("one\ntwo\nthree", textView().text.toString())
        assertEquals(4, textView().selectionStart)
        button("Undo").assertIsFocused().assertIsNotEnabled()
        button("Save").assertIsNotEnabled()
        button("Redo").assertIsEnabled().performClick()
        compose.waitForIdle()
        assertEquals("one\nXtwo\nthree", textView().text.toString())
        type("Y")
        assertEquals("one\nXYtwo\nthree", state.document?.text)
    }

    @Test
    fun `a keyboard's shortcuts work while the text has the focus`() {
        show(mode = InputMode.Keyboard)
        type("X")
        press(KeyEvent.KEYCODE_Z, meta = KeyEvent.META_CTRL_ON)
        assertEquals("one\ntwo\nthree", state.document?.text)
        press(KeyEvent.KEYCODE_Y, meta = KeyEvent.META_CTRL_ON)
        assertEquals("Xone\ntwo\nthree", state.document?.text)
        press(KeyEvent.KEYCODE_S, meta = KeyEvent.META_CTRL_ON)
        assertEquals(EditorIntent.Save, intents.last())
        press(KeyEvent.KEYCODE_F, meta = KeyEvent.META_CTRL_ON)
        compose.onNodeWithContentDescription("Find in this file").assertIsFocused()
    }

    @Test
    fun `find marks its matches, and the D-pad goes through the bar and back to the text`() {
        show()
        button("Find").performClick()
        val field = compose.onNodeWithContentDescription("Find in this file")
        field.assertIsFocused().performTextInput("t")
        compose.waitForIdle()
        compose.onNodeWithText("1 of 2").assertIsDisplayed()
        assertEquals(4, textView().selectionStart)

        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        button("Previous match").assertIsFocused()
        press(KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_CENTER)
        compose.onNodeWithText("2 of 2").assertIsDisplayed()
        assertEquals(8, textView().selectionStart)
        press(KeyEvent.KEYCODE_DPAD_UP)
        button("Save").assertIsFocused()
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        field.assertIsFocused()
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        assertTrue(textView().isFocused)
        button("Close find").performClick()
        compose.waitForIdle()
        assertTrue(textView().isFocused)
        assertEquals(8, textView().selectionStart)
    }

    @Test
    fun `the cursor stays when the screen is made again, and the text is not in its saved state`() {
        val restoration = show()
        press(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)
        type("secret")
        val cursor = textView().selectionStart
        assertFalse(textView().isSaveEnabled)
        restoration.emulateSavedInstanceStateRestore()
        compose.waitForIdle()
        assertEquals("one\ntsecretwo\nthree", textView().text.toString())
        assertEquals(cursor, textView().selectionStart)
    }

    @Test
    fun `a text that can only be read says why, has Save off, and scrolls with the D-pad`() {
        show(EditorSamples.opened("first line\n" + EditorSamples.config, ReadOnlyReason.TooLarge))
        listOf("UTF-8", "LF", "Read only: larger than 1 MB").forEach(::assertInStatusLine)
        button("Save").assertIsNotEnabled()
        button("Undo").assertDoesNotExist()
        button("Text of the file").assertIsFocused()
        repeat(9) { press(KeyEvent.KEYCODE_DPAD_DOWN) }
        compose.onNodeWithText("input_player1_button_29 = \"nul\"").assertIsDisplayed()
        repeat(10) { press(KeyEvent.KEYCODE_DPAD_UP) }
        compose.onNodeWithText("first line").assertIsDisplayed()
        press(KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN)
        button("Text of the file").assertIsFocused()
    }

    @Test
    fun `find goes to a match far down in a text that can only be read`() {
        show(EditorSamples.opened(EditorSamples.config, ReadOnlyReason.Storage))
        button("Find").performClick()
        compose.onNodeWithContentDescription("Find in this file").performTextInput("button_29")
        compose.waitForIdle()
        compose.onNodeWithText("input_player1_button_29 = \"nul\"").assertIsDisplayed()
    }

    @Test
    fun `unsaved text of a file that is read only now says so, and is offered as a copy`() {
        val draft = TextDraft("mine", TextFormat(), FileVersion("1"))
        val file = EditorSamples.file("file", ReadOnlyReason.Storage)
        show(reduce(EditorSamples.unread, EditorResult.Opened(file, draft)))
        compose.onNodeWithText("this storage can't be changed", substring = true).assertIsDisplayed()
        button("Save").assertIsNotEnabled()

        state = state.copy(question = EditorQuestion.Unsaved)
        compose.waitForIdle()
        compose.onNodeWithText("Save a copy").performClick()
        assertEquals(EditorIntent.Answer(EditorAnswer.SaveCopy), intents.last())
    }

    @Test
    fun `questions start on the answer that changes nothing`() {
        show()
        state = state.copy(question = EditorQuestion.Unsaved)
        compose.waitForIdle()
        compose.onNodeWithText("Keep editing").assertIsFocused()
        compose.onNodeWithText("Discard").performClick()
        assertEquals(EditorIntent.Answer(EditorAnswer.Discard), intents.last())

        state = state.copy(question = EditorQuestion.Changed)
        compose.onNodeWithText("Save a copy").performClick()
        assertEquals(EditorIntent.Answer(EditorAnswer.SaveCopy), intents.last())
        compose.onNodeWithText("Replace").performClick()
        assertEquals(EditorIntent.Answer(EditorAnswer.Replace), intents.last())
    }

    @Test
    fun `the encoding, mark and line endings are said`() {
        val format = TextFormat(TextEncoding.Utf16Le, hasMark = true, lineEnding = LineEnding.CrLf)
        show(EditorSamples.opened("a", format = format), InputMode.Touch)
        listOf("UTF-16 LE with BOM", "CRLF").forEach(::assertInStatusLine)
    }

    @Test
    fun `what cannot open, and what was not saved, say why`() {
        show(reduce(EditorSamples.unread, EditorResult.NotOpened(OpenProblem.NotText)))
        compose.onNodeWithText("This file isn't text, so it can't be edited here.").assertIsDisplayed()
        button("Back").assertIsFocused().performClick()
        assertEquals(EditorIntent.Back, intents.last())

        val notSaved = EditorMessage.Kind.NotSaved(FsError.VolumeUnavailable)
        state = reduce(EditorSamples.opened(), EditorResult.MessageRaised(notSaved))
        compose.waitForIdle()
        compose.onNodeWithText("Not saved. The storage isn't available. Is it still connected?").assertIsDisplayed()
    }

    @Test
    fun `typing in 1 MB does not lay out all of the text again`() {
        val line = "input_player1_button = \"nul\" # " + "x".repeat(40) + "\n"
        show(EditorSamples.opened(line.repeat(1024 * 1024 / line.length)))
        val layout = checkNotNull(textView().layout)
        repeat(3) { type("y") }
        assertTrue(state.document?.isDirty == true)
        assertSame(layout, textView().layout)
    }
}
