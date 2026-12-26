package io.github.ctorres345.hemisphere.feature.browser.grid

import io.github.ctorres345.hemisphere.core.fs.testing.file
import io.github.ctorres345.hemisphere.core.fs.testing.folder
import io.github.ctorres345.hemisphere.core.model.ViewMode
import io.github.ctorres345.hemisphere.feature.browser.BrowserViewModelFixture
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneIntent
import io.github.ctorres345.hemisphere.feature.browser.search.SearchState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Choosing List or Grid saves it for the pane's folder, and its listing follows. */
class GridChoiceTest : BrowserViewModelFixture() {
    @Test
    fun `the choice is for the open folder, and the others follow the default`() =
        runTest(main.dispatcher) {
            provider.addFolder(home, folder("Music"))
            provider.addFolder(music, file("a", size = 1))
            val viewModel = viewModel()
            assertEquals(ViewMode.List, viewModel.tab.shownAs)

            viewModel.send(PaneIntent.View(ViewMode.Grid, from = home))
            assertEquals(ViewMode.Grid, viewModel.tab.shownAs)
            viewModel.open("Music")
            assertEquals(ViewMode.List, viewModel.tab.shownAs)

            settings.setViewMode(ViewMode.Grid)
            assertEquals(ViewMode.Grid, viewModel.tab.shownAs)
        }

    @Test
    fun `a choice from a folder that is not open any more is dropped`() =
        runTest(main.dispatcher) {
            provider.addFolder(home, folder("Music"))
            val viewModel = viewModel()

            viewModel.send(PaneIntent.View(ViewMode.Grid, from = music))

            assertNull(folderViews.observeView(music).first())
            assertEquals(ViewMode.List, viewModel.tab.shownAs)
        }

    @Test
    fun `what a search found is a list, as each row says where it is`() =
        runTest(main.dispatcher) {
            settings.setViewMode(ViewMode.Grid)
            provider.addFolder(home, file("a", size = 1))
            val tab = viewModel().tab

            assertEquals(ViewMode.List, tab.copy(searches = mapOf(0 to SearchState())).shownAs)
        }
}
