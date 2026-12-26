package io.github.ctorres345.hemisphere.feature.browser.tabs

import io.github.ctorres345.hemisphere.core.fs.testing.InMemoryProvider
import io.github.ctorres345.hemisphere.core.fs.testing.file
import io.github.ctorres345.hemisphere.core.fs.testing.folder
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.model.root
import io.github.ctorres345.hemisphere.feature.browser.BrowserIntent
import io.github.ctorres345.hemisphere.feature.browser.BrowserMessage
import io.github.ctorres345.hemisphere.feature.browser.BrowserViewModel
import io.github.ctorres345.hemisphere.feature.browser.BrowserViewModelFixture
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneId
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneIntent
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneState
import io.github.ctorres345.hemisphere.feature.browser.pane.ScrollAnchor
import io.github.ctorres345.hemisphere.feature.browser.selection.SelectionAction
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Tabs through the ViewModel: opening, switching and closing them, and what each keeps. */
@OptIn(ExperimentalCoroutinesApi::class) // advanceUntilIdle
class TabTest : BrowserViewModelFixture() {
    private val rock = music.child("Rock")
    private val card = Volume(VolumeId("card"), "SD card", Volume.Kind.SdCard)
    private val cardFiles = InMemoryProvider()

    init {
        provider.addFolder(home, folder("Music"), file("a.txt"), file("b.txt"))
        provider.addFolder(music, folder("Rock"), file("song.mp3"))
        provider.addFolder(rock, file("live.mp3"))
        cardFiles.addFolder(card.root(), file("photo.jpg"))
    }

    private val BrowserViewModel.pane: PaneState get() = state.value.panes.getValue(PaneId.Left)

    private val BrowserViewModel.folders: List<FsPath> get() = pane.tabs.map { it.folder }

    private val BrowserViewModel.names get() = tab.listing.entries.map { it.name }

    private fun BrowserViewModel.tabs(intent: TabIntent) = send(PaneIntent.Tab(intent))

    private fun BrowserViewModel.step(forward: Boolean = true) = tabs(TabIntent.Step(forward))

    private fun BrowserViewModel.openInTab(name: String) {
        val entry = tab.listing.entries.first { it.name == name }
        send(PaneIntent.Act(SelectionAction.OpenInNewTab, from = tab.folder, entry))
    }

    @Test
    fun `each tab keeps its folder, history, place and selection`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()
            viewModel.open("Music")
            val song =
                viewModel.tab.listing.entries
                    .first { it.name == "song.mp3" }
            viewModel.send(PaneIntent.LongPress(song, from = music))
            val place = ScrollAnchor(focusedRow = "song.mp3", firstVisibleRow = "Rock", firstVisibleOffset = 5)

            viewModel.send(PaneIntent.Tab(TabIntent.New, leaving = place))
            assertEquals(listOf(home), viewModel.tab.backStack)
            assertEquals(emptySet<Any>(), viewModel.tab.selection)
            assertEquals(listOf("Music", "a.txt", "b.txt"), viewModel.names)

            viewModel.step()
            advanceUntilIdle()
            assertEquals(listOf(home, music), viewModel.tab.backStack)
            assertEquals(place, viewModel.tab.anchor)
            assertEquals(setOf(music.child("song.mp3").key), viewModel.tab.selection)

            viewModel.send(PaneIntent.Back) // clears the selection
            viewModel.send(PaneIntent.Back)
            assertEquals(listOf(home, home), viewModel.folders)
        }

    @Test
    fun `a tab left before its rows are back keeps the place it had`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()
            val place = ScrollAnchor(focusedRow = "a.txt", firstVisibleRow = "a.txt", firstVisibleOffset = 5)
            viewModel.send(PaneIntent.Tab(TabIntent.New, leaving = place))

            repeat(2) { viewModel.step() }
            viewModel.step()

            assertEquals(place, viewModel.tab.anchor)
        }

    @Test
    fun `an action that ends after the tab changed takes its rows out of the selection it came from`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()
            viewModel.tabs(TabIntent.New)
            viewModel.step()
            val file =
                viewModel.tab.listing.entries
                    .first { it.name == "a.txt" }
            viewModel.send(PaneIntent.LongPress(file, from = home))

            viewModel.onIntent(BrowserIntent.Pane(PaneId.Left, PaneIntent.Act(SelectionAction.Delete, from = home)))
            viewModel.onIntent(BrowserIntent.Pane(PaneId.Left, PaneIntent.Tab(TabIntent.Step(forward = true))))
            advanceUntilIdle()

            assertEquals(1, viewModel.pane.activeTab)
            assertEquals(emptySet<Any>(), viewModel.pane.tabs[0].selection)
        }

    @Test
    fun `a folder opens in a new tab beside the one it was in`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()

            viewModel.openInTab("Music")

            assertEquals(listOf(home, music), viewModel.folders)
            assertEquals(1, viewModel.pane.activeTab)
            assertEquals(listOf("Rock", "song.mp3"), viewModel.names)
            assertEquals(false, viewModel.tab.canGoBack)
        }

    @Test
    fun `a new tab opens at the root of the storage that is open`() =
        runTest(main.dispatcher) {
            volumes.mount(card, cardFiles)
            val viewModel = viewModel()
            viewModel.open("Music")
            viewModel.open("Rock")

            viewModel.tabs(TabIntent.New)
            viewModel.onIntent(BrowserIntent.OpenPlace(card.root(), leaving = null))
            viewModel.tabs(TabIntent.New)

            assertEquals(listOf(rock, card.root(), card.root()), viewModel.folders)
        }

    @Test
    fun `the next tab after the last is the first, and the one before the first the last`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()
            viewModel.step()
            assertEquals(1, viewModel.pane.tabs.size)
            repeat(2) { viewModel.tabs(TabIntent.New) }

            viewModel.step()
            assertEquals(0, viewModel.pane.activeTab)
            viewModel.step(forward = false)
            assertEquals(2, viewModel.pane.activeTab)
            viewModel.tabs(TabIntent.Show(viewModel.pane.tabs[1].id))
            assertEquals(1, viewModel.pane.activeTab)
        }

    @Test
    fun `only the tab shown is watched, and one shown again is read again, its rows on screen all along`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()
            viewModel.openInTab("Music")
            advanceUntilIdle()
            assertEquals(1, provider.openWatchers)

            provider.putFile(home.child("new.txt"), byteArrayOf())
            advanceUntilIdle()
            assertEquals(
                3,
                viewModel.pane.tabs[0]
                    .listing.entries.size,
            )

            val calls = provider.listCalls
            viewModel.step()
            assertTrue(
                viewModel.tab.listing.entries
                    .isNotEmpty(),
            )
            advanceUntilIdle()

            assertEquals(calls + 1, provider.listCalls)
            assertEquals(1, provider.openWatchers)
            assertEquals(listOf("Music", "a.txt", "b.txt", "new.txt"), viewModel.names)
        }

    @Test
    fun `a selected row that went while its tab was hidden leaves the selection`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()
            listOf("a.txt", "b.txt").forEach { name ->
                viewModel.send(
                    PaneIntent.Mark(
                        viewModel.tab.listing.entries
                            .first { it.name == name },
                        from = home,
                    ),
                )
            }
            viewModel.tabs(TabIntent.New)
            provider.delete(home.child("a.txt"))

            viewModel.step()
            advanceUntilIdle()

            assertEquals(setOf(home.child("b.txt").key), viewModel.tab.selection)
        }

    @Test
    fun `what is on the clipboard stays when the tab changes`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()
            val file =
                viewModel.tab.listing.entries
                    .first { it.name == "a.txt" }
            viewModel.send(PaneIntent.Act(SelectionAction.Copy, from = home, file))
            val clipboard = viewModel.state.value.shell.clipboard
            assertNotNull(clipboard)

            viewModel.openInTab("Music")
            viewModel.step()

            assertEquals(clipboard, viewModel.state.value.shell.clipboard)
        }

    @Test
    fun `a closed tab makes way for the one after it, the last for the one before, and the only one stays`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()
            viewModel.openInTab("Music")
            viewModel.openInTab("Rock")
            viewModel.tabs(TabIntent.Show(viewModel.pane.tabs[1].id))

            viewModel.tabs(TabIntent.Close(viewModel.tab.id))
            assertEquals(rock, viewModel.tab.folder)
            viewModel.tabs(TabIntent.Close(viewModel.tab.id))
            assertEquals(home, viewModel.tab.folder)
            viewModel.tabs(TabIntent.Close(viewModel.tab.id))
            advanceUntilIdle()

            assertEquals(listOf(home), viewModel.folders)
            assertEquals(1, provider.openWatchers)
        }

    @Test
    fun `a ninth tab does not open, and the user is told`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()
            repeat(MAX_TABS - 1) { viewModel.tabs(TabIntent.New) }
            assertNull(viewModel.state.value.message)
            val eight = viewModel.pane

            viewModel.openInTab("Music")

            assertEquals(eight, viewModel.pane)
            assertEquals(
                BrowserMessage.Kind.TooManyTabs,
                viewModel.state.value.message
                    ?.kind,
            )
        }

    @Test
    fun `when a card is pulled every tab that shows it goes home, also those not on screen`() =
        runTest(main.dispatcher) {
            volumes.mount(card, cardFiles)
            val viewModel = viewModel()
            viewModel.onIntent(BrowserIntent.OpenPlace(card.root(), leaving = null))
            viewModel.tabs(TabIntent.New)
            viewModel.tabs(TabIntent.New)
            viewModel.onIntent(BrowserIntent.OpenPlace(music, leaving = null))
            assertEquals(listOf(card.root(), card.root(), music), viewModel.folders)
            val ids = viewModel.pane.tabs.map { it.id }

            volumes.unmount(card.id)
            advanceUntilIdle()

            assertEquals(listOf(home, home, music), viewModel.folders)
            assertEquals(ids, viewModel.pane.tabs.map { it.id })
            assertNull(viewModel.state.value.message)
            viewModel.step()
            advanceUntilIdle()
            assertEquals(listOf("Music", "a.txt", "b.txt"), viewModel.names)
        }

    @Test
    fun `each pane has tabs of its own`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()
            viewModel.onIntent(BrowserIntent.WindowChanged(handheld))

            viewModel.onIntent(BrowserIntent.Pane(PaneId.Right, PaneIntent.Tab(TabIntent.New)))

            assertEquals(1, viewModel.pane.tabs.size)
            assertEquals(
                2,
                viewModel.state.value.panes
                    .getValue(PaneId.Right)
                    .tabs.size,
            )
        }
}
