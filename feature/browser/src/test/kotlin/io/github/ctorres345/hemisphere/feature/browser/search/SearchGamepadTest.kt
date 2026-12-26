package io.github.ctorres345.hemisphere.feature.browser.search

import android.view.KeyEvent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.requestFocus
import io.github.ctorres345.hemisphere.core.fs.testing.FsCall
import io.github.ctorres345.hemisphere.core.fs.testing.file
import io.github.ctorres345.hemisphere.feature.browser.BrowserIntent
import io.github.ctorres345.hemisphere.feature.browser.gamepad.GamepadScreenFixture
import io.github.ctorres345.hemisphere.feature.browser.open.OpenAsType
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneId
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneIntent
import io.github.ctorres345.hemisphere.feature.browser.selection.SelectionAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A search with a gamepad, from the button to a result and back (HEM-141). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h914dp-port")
class SearchGamepadTest : GamepadScreenFixture() {
    @Before
    fun fillMusic() {
        provider.addFolder(music, *files("live b.txt", "song.mp3"), file("other b.txt"))
    }

    private val field get() = compose.onNode(hasSetTextAction())

    private fun chooseSearch(pane: PaneId = PaneId.Left) {
        val buttons = compose.onAllNodesWithContentDescription("Search this folder")
        buttons[if (dual) pane.ordinal else 0].requestFocus()
        press(KeyEvent.KEYCODE_BUTTON_A)
    }

    private fun type(text: String) {
        field.performTextInput(text)
        main.dispatcher.scheduler.advanceTimeBy(1_000)
        settle()
    }

    /** The keyboard's Search button. */
    private fun submit() {
        field.performImeAction()
        settle()
    }

    private fun back() {
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        settle()
    }

    private fun focusedTexts(): List<String> =
        compose
            .onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Focused, true))
            .fetchSemanticsNodes()
            .flatMap { node -> node.config.getOrElseNullable(SemanticsProperties.Text) { null }.orEmpty() }
            .map { it.text }

    @Test
    fun `the search opens with its field focused, and Back returns to the row the user was on`() {
        show()
        row("b.txt").requestFocus()
        settle()

        chooseSearch()
        field.assertIsFocused()
        back()

        assertNull(viewModel.tab.search)
        assertEquals("b.txt", focusedName())
    }

    @Test
    fun `Down goes from the field over the chip to the results`() {
        show()
        chooseSearch()
        type("b.txt")

        press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNode(isToggleable() and hasText("All storage")).assertIsFocused()
        press(KeyEvent.KEYCODE_DPAD_DOWN)

        assertEquals("b.txt", focusedTexts().first())
        press(KeyEvent.KEYCODE_DPAD_UP)
        press(KeyEvent.KEYCODE_DPAD_UP)
        field.assertIsFocused()
    }

    @Test
    fun `Search on the keyboard goes to the first result`() {
        show()
        chooseSearch()
        type("live")

        field.performImeAction()
        settle()

        assertEquals("live b.txt", focusedTexts().first())
    }

    @Test
    fun `a file among the results opens from its own folder`() {
        show()
        chooseSearch()
        type("live")
        field.performImeAction()
        settle()

        press(KeyEvent.KEYCODE_BUTTON_A)

        val opening = viewModel.state.value.opening
        assertEquals(music.child("live b.txt"), opening?.file?.path)
    }

    @Test
    fun `Open with and Open as take a result from its own folder`() {
        show()
        chooseSearch()
        type("live")
        val result = viewModel.tab.rows.single()

        viewModel.send(PaneIntent.Act(SelectionAction.OpenWith, from = music, entry = result.entry))
        val openWith = viewModel.state.value.opening
        viewModel.send(PaneIntent.OpenAs(result.entry, from = music, type = OpenAsType.Image))
        val openAs = viewModel.state.value.opening

        assertEquals(listOf(result.path, result.path), listOf(openWith?.file?.path, openAs?.file?.path))
    }

    @Test
    fun `without a result the focus stays in the field`() {
        show()
        chooseSearch()
        type("nothing like it")

        field.performImeAction()
        settle()

        field.assertIsFocused()
        compose.onNodeWithText("Nothing found").assertExists()
    }

    @Test
    @Config(qualifiers = "w960dp-h540dp-land")
    fun `without a result the focus stays in the field in Dual too`() {
        show()
        chooseSearch()
        type("nothing like it")

        submit()

        field.assertIsFocused()
    }

    @Test
    fun `Search pressed before the search ends without a result keeps the focus in the field`() {
        show()
        chooseSearch()
        val reading = provider.stallNext(FsCall.List)
        type("nothing like it")

        submit()
        reading.release()
        main.dispatcher.scheduler.advanceTimeBy(1_000)
        settle()

        compose.onNodeWithText("Nothing found").assertExists()
        field.assertIsFocused()
    }

    @Test
    fun `Right at the end of the name goes to Clear, and Left at its start to Close`() {
        show()
        chooseSearch()
        type("live")

        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.onNodeWithContentDescription("Clear").assertIsFocused()
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals("", viewModel.tab.search?.text)
        field.assertIsFocused()
        press(KeyEvent.KEYCODE_DPAD_LEFT)

        compose.onNodeWithContentDescription("Close search").assertIsFocused()
    }

    @Test
    fun `a shorter name shows its first results, not those of the longer one`() {
        provider.addFolder(music, *files(*Array(60) { "track ${it + 1}.mp3" }))
        show()
        chooseSearch()
        type("track 50")
        compose.onNodeWithText("track 50.mp3").assertIsDisplayed()

        field.performTextReplacement("track")
        main.dispatcher.scheduler.advanceTimeBy(1_000)
        settle()

        compose.onNodeWithText("track 1.mp3").assertIsDisplayed()
    }

    @Test
    fun `too many results stop at the limit, and the screen says so`() {
        provider.addFolder(music, *files(*Array(1_001) { "track $it.mp3" }))
        show()
        chooseSearch()

        type("track")

        compose.onNodeWithText("Showing the first 1,000. Type more of the name.").assertExists()
        assertEquals(1_000, viewModel.tab.rows.size)
    }

    @Test
    fun `Back from a folder opened in the results returns to the same row`() {
        show()
        chooseSearch()
        type("us")
        field.performImeAction()
        settle()
        assertEquals("Music", focusedTexts().first())

        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(music, viewModel.tab.folder)
        back()

        assertNotNull(viewModel.tab.search)
        assertEquals("Music", focusedTexts().first())
    }

    @Test
    fun `Show in folder focuses the row there, and Back returns to the result`() {
        show()
        chooseSearch()
        type("b.txt")
        field.performImeAction()
        settle()
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        assertEquals("live b.txt", focusedTexts().first())

        press(KeyEvent.KEYCODE_BUTTON_X)
        compose.onNodeWithText("Show in folder").requestFocus()
        pressInPopup(Key.Enter)

        assertEquals(music, viewModel.tab.folder)
        assertEquals("live b.txt", focusedName())
        back()
        assertEquals("live b.txt", focusedTexts().first())
    }

    @Test
    @Config(qualifiers = "w960dp-h540dp-land")
    fun `the right pane searches by itself and keeps the focus`() {
        show()
        viewModel.onIntent(BrowserIntent.Activate(PaneId.Right))
        settle()

        chooseSearch(PaneId.Right)
        field.assertIsFocused()
        type("live")
        submit()

        assertEquals("live b.txt", focusedTexts().first())
        val searches =
            viewModel.state.value.panes
                .mapValues { (_, pane) -> pane.tab.search?.text }
        assertEquals(mapOf(PaneId.Left to null, PaneId.Right to "live"), searches)
        back()
        compose.onNodeWithContentDescription("Close search").assertDoesNotExist()
        assertEquals(PaneId.Right, viewModel.state.value.shell.activePane)
    }
}
