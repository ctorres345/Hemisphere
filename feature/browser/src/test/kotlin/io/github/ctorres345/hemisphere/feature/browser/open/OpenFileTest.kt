package io.github.ctorres345.hemisphere.feature.browser.open

import android.webkit.MimeTypeMap
import io.github.ctorres345.hemisphere.core.fs.testing.file
import io.github.ctorres345.hemisphere.core.fs.testing.folder
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.ProviderRef
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.feature.browser.BrowserIntent
import io.github.ctorres345.hemisphere.feature.browser.BrowserMessage
import io.github.ctorres345.hemisphere.feature.browser.BrowserResult
import io.github.ctorres345.hemisphere.feature.browser.BrowserUiState
import io.github.ctorres345.hemisphere.feature.browser.BrowserViewModel
import io.github.ctorres345.hemisphere.feature.browser.BrowserViewModelFixture
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneId
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneIntent
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneState
import io.github.ctorres345.hemisphere.feature.browser.reduce
import io.github.ctorres345.hemisphere.feature.browser.selection.SelectionAction
import io.github.ctorres345.hemisphere.feature.browser.selection.rowActions
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** A tap on a file asks the screen to open it, with the type its extension has on Android. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OpenFileTest : BrowserViewModelFixture() {
    private val photo = file("Photo.JPG")

    @Before
    fun fillHome() {
        shadowOf(MimeTypeMap.getSingleton()).addExtensionMimeTypeMapping("jpg", "image/jpeg")
        provider.addFolder(home, folder("Music"), photo, file("game.gba"), file("README"))
        provider.addFolder(music, file("a.jpg"))
    }

    private val BrowserViewModel.opening get() = state.value.opening

    private fun BrowserViewModel.ends(problem: OpenProblem?) = onIntent(BrowserIntent.FileOpened(opening!!.id, problem))

    @Test
    fun `a tap on a file opens it with its type and leaves the folder as it is`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()
            val before = viewModel.tab

            viewModel.open("Photo.JPG")

            assertEquals(FileToOpen(PaneId.Left, home, home.child("Photo.JPG"), "image/jpeg"), viewModel.opening?.file)
            assertEquals(before, viewModel.tab)
        }

    @Test
    fun `an unknown or missing extension opens as any type`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()

            viewModel.open("game.gba")
            assertEquals("*/*", viewModel.opening?.file?.mimeType)
            viewModel.open("README")
            assertEquals("*/*", viewModel.opening?.file?.mimeType)
        }

    @Test
    fun `a file Android only knows as plain data is of unknown type`() {
        shadowOf(MimeTypeMap.getSingleton()).addExtensionMimeTypeMapping("bin", "application/octet-stream")

        assertEquals("*/*", mimeTypeOf("game.bin"))
        assertTrue(file("game.bin").hasUnknownType)
    }

    @Test
    fun `a tap uses the default app, except for a file of unknown type`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()

            viewModel.open("Photo.JPG")
            assertEquals(false, viewModel.opening?.file?.choose)
            viewModel.open("game.gba")
            assertEquals(true, viewModel.opening?.file?.choose)
        }

    @Test
    fun `Open with lets the user choose the app, also while selecting`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()
            viewModel.send(PaneIntent.LongPress(folder("Music"), from = home))
            val before = viewModel.tab

            viewModel.send(PaneIntent.Act(SelectionAction.OpenWith, from = home, entry = photo))

            assertEquals(
                FileToOpen(PaneId.Left, home, home.child("Photo.JPG"), "image/jpeg", choose = true),
                viewModel.opening?.file,
            )
            assertEquals(before, viewModel.tab)
        }

    @Test
    fun `Open as opens the file as the type picked`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()
            val types = listOf("text/plain", "image/*", "video/*", "audio/*", "*/*")

            OpenAsType.entries.zip(types).forEach { (type, mimeType) ->
                viewModel.send(PaneIntent.OpenAs(file("README"), from = home, type = type))
                assertEquals(
                    FileToOpen(PaneId.Left, home, home.child("README"), mimeType, choose = true),
                    viewModel.opening?.file,
                )
            }
        }

    @Test
    fun `Open with and Open as do nothing for a folder, or from a folder left behind`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()
            viewModel.send(PaneIntent.Act(SelectionAction.OpenWith, from = home, entry = folder("Music")))
            assertNull(viewModel.opening)

            viewModel.open("Music")
            viewModel.send(PaneIntent.Act(SelectionAction.OpenWith, from = home, entry = photo))
            viewModel.send(PaneIntent.OpenAs(photo, from = home, type = OpenAsType.Image))

            assertNull(viewModel.opening)
        }

    @Test
    fun `a row's menu has Open with for files and Open as for files of unknown type`() {
        val open = listOf(SelectionAction.OpenWith, SelectionAction.OpenAs)

        assertEquals(open, open.filter { it in file("README").rowActions(found = false) })
        assertEquals(listOf(SelectionAction.OpenWith), open.filter { it in photo.rowActions(found = false) })
        assertEquals(emptyList<SelectionAction>(), open.filter { it in folder("Music").rowActions(found = false) })
    }

    @Test
    fun `a tap on a folder still opens the folder`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()

            viewModel.open("Music")

            assertEquals(music, viewModel.tab.folder)
            assertNull(viewModel.opening)
        }

    @Test
    fun `a tap while selecting selects the file, and a tap from a folder left behind does nothing`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()
            viewModel.send(PaneIntent.LongPress(folder("Music"), from = home))
            viewModel.open("Photo.JPG")
            assertEquals(2, viewModel.tab.selection.size)
            assertNull(viewModel.opening)
            viewModel.send(PaneIntent.ClearSelection)

            viewModel.open("Music")
            viewModel.send(PaneIntent.OpenEntry(photo, from = home, leaving = null))

            assertNull(viewModel.opening)
        }

    @Test
    fun `the same file opens again once the first opening ended`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()
            viewModel.open("Photo.JPG")
            val first = viewModel.opening!!
            viewModel.ends(null)
            assertNull(viewModel.opening)
            assertNull(viewModel.state.value.message)

            viewModel.open("Photo.JPG")

            assertNotEquals(first.id, viewModel.opening?.id)
        }

    @Test
    fun `a file that did not open leaves a message`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()
            listOf(OpenProblem.NoApp, OpenProblem.Failed(FsError.NotFound)).forEach { problem ->
                viewModel.open("Photo.JPG")
                viewModel.ends(problem)

                assertNull(viewModel.opening)
                assertEquals(
                    BrowserMessage.Kind.NotOpened(problem),
                    viewModel.state.value.message
                        ?.kind,
                )
            }
        }

    @Test
    fun `the end of an older opening leaves the newer one waiting`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()
            viewModel.open("Photo.JPG")
            val older = viewModel.opening!!.id
            viewModel.open("game.gba")

            viewModel.onIntent(BrowserIntent.FileOpened(older, OpenProblem.NoApp))

            assertEquals(home.child("game.gba"), viewModel.opening?.file?.path)
            assertNull(viewModel.state.value.message)
        }

    @Test
    fun `a file in a folder known by its id stays waiting`() {
        val cloud = FsPath.root(VolumeId("cloud"), idAddressed = true).child("Docs", ProviderRef("folder-1"))
        val waiting = FileToOpen(PaneId.Left, cloud, cloud.child("a.jpg", ProviderRef("file-1")), "image/jpeg")
        val state = BrowserUiState(panes = mapOf(PaneId.Left to PaneState.on(cloud)))

        val next = reduce(state, BrowserResult.OpenFile(OpenFileResult.Asked(waiting)))

        assertEquals(waiting, next.opening?.file)
    }

    @Test
    fun `leaving the folder drops a file still waiting`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()
            viewModel.open("Photo.JPG")

            viewModel.open("Music")

            assertNull(viewModel.opening)
        }
}
