package io.github.ctorres345.hemisphere.feature.browser.pane

import io.github.ctorres345.hemisphere.core.fs.testing.file
import io.github.ctorres345.hemisphere.core.fs.testing.folder
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.feature.browser.BrowserIntent
import io.github.ctorres345.hemisphere.feature.browser.BrowserViewModelFixture
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** The item counts of the folders in a pane, from the rows it reports to its state. */
@OptIn(ExperimentalCoroutinesApi::class) // advanceUntilIdle
class FolderCountsTest : BrowserViewModelFixture() {
    @Test
    fun `the folders a pane shows get their item count`() =
        runTest(main.dispatcher) {
            provider.addFolder(home, folder("Music"), folder("Empty"))
            provider.addFolder(music, file("a.mp3"), file("b.mp3"))
            provider.addFolder(home.child("Empty"))
            val viewModel = viewModel()
            viewModel.onIntent(BrowserIntent.Started)
            advanceUntilIdle()

            val folders =
                viewModel.tab.listing.entries
                    .filter { it.kind == Entry.Kind.Folder }
            viewModel.send(PaneIntent.FoldersShown(folders, from = home))
            advanceUntilIdle()

            assertEquals(mapOf(music.key to 2, home.child("Empty").key to 0), viewModel.tab.counts)
        }

    @Test
    fun `a folder Android keeps private is never read for its count`() =
        runTest(main.dispatcher) {
            val android = home.child("Android")
            provider.addFolder(home, folder("Android"))
            provider.addFolder(android, folder("data"), folder("media"))
            provider.addFolder(android.child("data"), file("private.bin"))
            provider.addFolder(android.child("media"))
            val viewModel = viewModel()
            viewModel.onIntent(BrowserIntent.Started)
            advanceUntilIdle()
            viewModel.open("Android")
            advanceUntilIdle()

            viewModel.send(PaneIntent.FoldersShown(viewModel.tab.listing.entries, from = android))
            advanceUntilIdle()

            assertEquals(mapOf(android.child("media").key to 0), viewModel.tab.counts)
        }
}
