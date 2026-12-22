package io.github.ctorres345.hemisphere.feature.browser.sort

import io.github.ctorres345.hemisphere.core.fs.testing.file
import io.github.ctorres345.hemisphere.core.fs.testing.folder
import io.github.ctorres345.hemisphere.core.model.FolderSort
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.Listing
import io.github.ctorres345.hemisphere.feature.browser.BrowserIntent
import io.github.ctorres345.hemisphere.feature.browser.BrowserViewModel
import io.github.ctorres345.hemisphere.feature.browser.BrowserViewModelFixture
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneId
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneIntent
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneResult
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneState
import io.github.ctorres345.hemisphere.feature.browser.pane.reducePane
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Choosing a sort saves it for the pane's folder, and the pane's listing carries the saved sort. */
class SortReducerTest : BrowserViewModelFixture() {
    private val bySize = FolderSort(FolderSort.Field.Size, descending = true)

    private fun BrowserViewModel.names() = tab.listing.entries.map { it.name }

    private suspend fun savedSort(folder: FsPath) = folderViews.observe(folder).first()

    @Test
    fun `the listing's sort reaches the pane, and is not known before it`() {
        val pane = PaneState.on(home)
        assertNull(pane.tab.listing.sort)

        val listing = Listing(listOf(file("a")), complete = true, sort = bySize)

        assertEquals(bySize, reducePane(pane, PaneResult.ListingChanged(home, listing)).tab.listing.sort)
    }

    @Test
    fun `choosing a sort saves it for the open folder and reorders the rows`() =
        runTest(main.dispatcher) {
            provider.addFolder(home, folder("Music"), file("a", size = 1), file("b", size = 2))
            val viewModel = viewModel()
            assertEquals(FolderSort.DEFAULT, viewModel.tab.listing.sort)

            viewModel.send(PaneIntent.Sort(bySize, from = home))

            assertEquals(bySize, savedSort(home))
            assertEquals(FolderSort.DEFAULT, savedSort(music))
            assertEquals(bySize, viewModel.tab.listing.sort)
            assertEquals(listOf("Music", "b", "a"), viewModel.names())
        }

    @Test
    fun `a folder keeps its sort when the user comes back to it`() =
        runTest(main.dispatcher) {
            provider.addFolder(home, folder("Music"))
            provider.addFolder(music, file("a", size = 1), file("b", size = 2))
            val viewModel = viewModel()
            viewModel.open("Music")
            viewModel.send(PaneIntent.Sort(bySize, from = music))

            viewModel.send(PaneIntent.Back)
            assertEquals(FolderSort.DEFAULT, viewModel.tab.listing.sort)
            viewModel.open("Music")

            assertEquals(bySize, viewModel.tab.listing.sort)
            assertEquals(listOf("b", "a"), viewModel.names())
        }

    @Test
    fun `in Dual a sort is saved for the folder of the pane it was chosen in`() =
        runTest(main.dispatcher) {
            provider.addFolder(home, folder("Music"))
            provider.addFolder(music, file("a", size = 1), file("b", size = 2))
            val viewModel = viewModel()
            viewModel.onIntent(BrowserIntent.WindowChanged(handheld))
            viewModel.onIntent(
                BrowserIntent.Pane(PaneId.Right, PaneIntent.OpenEntry(folder("Music"), from = home, leaving = null)),
            )

            viewModel.onIntent(BrowserIntent.Pane(PaneId.Right, PaneIntent.Sort(bySize, from = music)))

            assertEquals(bySize, savedSort(music))
            assertEquals(FolderSort.DEFAULT, savedSort(home))
        }

    @Test
    fun `a sort chosen in a folder already left is dropped`() =
        runTest(main.dispatcher) {
            provider.addFolder(home, folder("Music"))
            provider.addFolder(music)
            val viewModel = viewModel()
            viewModel.open("Music")

            viewModel.send(PaneIntent.Sort(bySize, from = home))

            assertEquals(FolderSort.DEFAULT, savedSort(home))
            assertEquals(FolderSort.DEFAULT, savedSort(music))
        }
}
