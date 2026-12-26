package io.github.ctorres345.hemisphere.feature.browser.edit

import android.webkit.MimeTypeMap
import io.github.ctorres345.hemisphere.core.fs.testing.file
import io.github.ctorres345.hemisphere.core.fs.testing.folder
import io.github.ctorres345.hemisphere.core.model.insideArchive
import io.github.ctorres345.hemisphere.feature.browser.BrowserIntent
import io.github.ctorres345.hemisphere.feature.browser.BrowserViewModelFixture
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneIntent
import io.github.ctorres345.hemisphere.feature.browser.selection.SelectionAction
import io.github.ctorres345.hemisphere.feature.browser.selection.rowActions
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** "Edit text" in a file's menu: which files have it, and that it asks the screen to open the editor. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EditTextTest : BrowserViewModelFixture() {
    private val inside = home.child("games.zip").insideArchive()

    @Before
    fun fill() {
        with(shadowOf(MimeTypeMap.getSingleton())) {
            addExtensionMimeTypeMapping("txt", "text/plain")
            addExtensionMimeTypeMapping("json", "application/json")
            addExtensionMimeTypeMapping("jpg", "image/jpeg")
        }
        provider.addFolder(home, folder("Music"), file("notes.txt"), file("photo.jpg"), file("games.zip"))
        provider.addFolder(inside, file("read.txt"))
    }

    private fun offers(name: String) = SelectionAction.EditText in file(name).rowActions(found = false)

    @Test
    fun `text files and files of unknown type offer it, others do not`() {
        for (name in listOf("notes.txt", "a.json", "A.CFG", "game.m3u", "disc.cue", "README", "x.unknown")) {
            assertTrue(name, offers(name))
        }
        assertFalse(offers("photo.jpg"))
        assertFalse(SelectionAction.EditText in file("notes.txt").rowActions(found = false, readOnly = true))
    }

    @Test
    fun `it asks for the editor once, and a tap still opens another app`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()

            viewModel.send(PaneIntent.Act(SelectionAction.EditText, from = home, entry = file("notes.txt")))
            assertEquals(home.child("notes.txt"), viewModel.state.value.editing)
            assertNull(viewModel.state.value.opening)

            viewModel.onIntent(BrowserIntent.EditorOpened)
            assertNull(viewModel.state.value.editing)

            viewModel.open("notes.txt")
            assertNull(viewModel.state.value.editing)
            assertEquals(
                home.child("notes.txt"),
                viewModel.state.value.opening
                    ?.file
                    ?.path,
            )
        }

    @Test
    fun `a file that is no text, or is in an archive, does not open in it`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()
            viewModel.send(PaneIntent.Act(SelectionAction.EditText, from = home, entry = file("photo.jpg")))
            assertNull(viewModel.state.value.editing)

            viewModel.open("games.zip")
            viewModel.send(PaneIntent.Act(SelectionAction.EditText, from = inside, entry = file("read.txt")))
            assertNull(viewModel.state.value.editing)
        }
}
