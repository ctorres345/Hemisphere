package io.github.ctorres345.hemisphere.feature.browser.pane

import io.github.ctorres345.hemisphere.core.fs.testing.file
import io.github.ctorres345.hemisphere.core.fs.testing.folder
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobRequest
import io.github.ctorres345.hemisphere.feature.browser.BrowserIntent
import io.github.ctorres345.hemisphere.feature.browser.BrowserViewModel
import io.github.ctorres345.hemisphere.feature.browser.BrowserViewModelFixture
import io.github.ctorres345.hemisphere.feature.browser.clipboard.ClipboardIntent
import io.github.ctorres345.hemisphere.feature.browser.selection.SelectionAction
import io.github.ctorres345.hemisphere.feature.browser.selection.keyOf
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/** The switch for hidden files, and what it does to the panes. */
class HiddenFilesTest : BrowserViewModelFixture() {
    private val hidden = file(".env", size = 1)

    @Before
    fun fillHome() {
        provider.addFolder(home, folder("Music"), hidden, file("a.txt", size = 1))
        provider.addFolder(music, file(".nomedia", size = 0))
    }

    private fun BrowserViewModel.names(pane: PaneId = PaneId.Left) =
        state.value.panes
            .getValue(pane)
            .tab.listing.entries
            .map { it.name }

    @Test
    fun `hidden files are off at first, and Select all takes only the rows shown`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()
            assertEquals(listOf("Music", "a.txt"), viewModel.names())

            viewModel.send(PaneIntent.LongPress(file("a.txt", size = 1), from = home))
            viewModel.send(PaneIntent.SelectAll)

            assertEquals(setOf("Music", "a.txt").map { home.child(it).key }.toSet(), viewModel.tab.selection)
        }

    @Test
    fun `the switch is saved and changes the rows of both panes at once`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()
            viewModel.onIntent(BrowserIntent.WindowChanged(handheld))

            viewModel.send(PaneIntent.ShowHidden(true))

            assertEquals(true, settings.settings.first().showHiddenFiles)
            for (pane in PaneId.entries) assertEquals(listOf("Music", ".env", "a.txt"), viewModel.names(pane))

            viewModel.send(PaneIntent.ShowHidden(false))
            for (pane in PaneId.entries) assertEquals(listOf("Music", "a.txt"), viewModel.names(pane))
        }

    @Test
    fun `a selected hidden file leaves the selection when it is hidden again`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()
            viewModel.send(PaneIntent.ShowHidden(true))
            viewModel.send(PaneIntent.LongPress(hidden, from = home))
            viewModel.send(PaneIntent.OpenEntry(file("a.txt", size = 1), from = home, leaving = null))
            assertEquals(2, viewModel.tab.selection.size)

            viewModel.send(PaneIntent.ShowHidden(false))

            assertEquals(setOf(viewModel.tab.keyOf(file("a.txt"))), viewModel.tab.selection)
        }

    @Test
    fun `it leaves the selection too when the folder was not read to its end`() =
        runTest(main.dispatcher) {
            settings.setShowHiddenFiles(true)
            provider.failNext(home, FsError.Io("disk"), failAfterBatches = 1)
            val viewModel = viewModel()
            assertEquals(FsError.Io("disk"), viewModel.tab.listing.error)
            viewModel.send(PaneIntent.LongPress(hidden, from = home))
            viewModel.send(PaneIntent.OpenEntry(file("a.txt", size = 1), from = home, leaving = null))

            viewModel.send(PaneIntent.ShowHidden(false))

            assertEquals(setOf(viewModel.tab.keyOf(file("a.txt"))), viewModel.tab.selection)
        }

    @Test
    fun `a copied hidden file is still pasted after hidden files are turned off`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()
            viewModel.send(PaneIntent.ShowHidden(true))
            viewModel.send(PaneIntent.Act(SelectionAction.Copy, from = home, entry = hidden))
            viewModel.send(PaneIntent.ShowHidden(false))
            viewModel.open("Music")

            viewModel.onIntent(BrowserIntent.Clipboard(ClipboardIntent.Paste(music)))

            assertEquals(listOf(JobRequest(JobKind.Copy, listOf(home.child(".env")), music)), jobs.enqueued)
        }

    @Test
    fun `a folder with only hidden files says so instead of being empty`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()

            viewModel.open("Music")

            assertEquals(0 to 1, viewModel.tab.listing.run { entries.size to hiddenLeftOut })
        }
}
