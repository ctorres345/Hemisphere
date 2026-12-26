package io.github.ctorres345.hemisphere.feature.browser.search

import io.github.ctorres345.hemisphere.core.fs.testing.FsCall
import io.github.ctorres345.hemisphere.core.fs.testing.InMemoryProvider
import io.github.ctorres345.hemisphere.core.fs.testing.file
import io.github.ctorres345.hemisphere.core.fs.testing.folder
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobRequest
import io.github.ctorres345.hemisphere.core.model.LocatedEntry
import io.github.ctorres345.hemisphere.core.model.PaneLayout
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.model.root
import io.github.ctorres345.hemisphere.feature.browser.BrowserIntent
import io.github.ctorres345.hemisphere.feature.browser.BrowserMessage
import io.github.ctorres345.hemisphere.feature.browser.BrowserViewModel
import io.github.ctorres345.hemisphere.feature.browser.BrowserViewModelFixture
import io.github.ctorres345.hemisphere.feature.browser.clipboard.ClipboardIntent
import io.github.ctorres345.hemisphere.feature.browser.delete.DeleteIntent
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneId
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneIntent
import io.github.ctorres345.hemisphere.feature.browser.pane.ScrollAnchor
import io.github.ctorres345.hemisphere.feature.browser.rename.NameIntent
import io.github.ctorres345.hemisphere.feature.browser.selection.SelectionAction
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** A search in a tab, over the real ViewModel and folders in memory: what it lists, and what works on its results. */
@OptIn(ExperimentalCoroutinesApi::class) // advanceTimeBy
class SearchReducerTest : BrowserViewModelFixture() {
    private val live = music.child("Live")
    private val card = Volume(VolumeId("1234-ABCD"), "SD card", Volume.Kind.SdCard)

    @Before
    fun fillHome() {
        provider.addFolder(home, folder("Music"), folder("ROMs"), file("song list.txt", size = 1))
        provider.addFolder(music, folder("Live"), file("Song A.mp3", size = 10), file("other.mp3", size = 10))
        provider.addFolder(live, file("song b.mp3", size = 100), folder("Songs"))
        provider.addFolder(live.child("Songs"), file("song c.mp3", size = 1_000))
        provider.addFolder(home.child("ROMs"), file("racer.gba", size = 1))
    }

    private fun mountCard(vararg names: String) =
        volumes.mount(
            card,
            InMemoryProvider().apply { addFolder(card.root(), *names.map { file(it, size = 1) }.toTypedArray()) },
        )

    private fun test(block: suspend TestScope.() -> Unit) = runTest(main.dispatcher, testBody = block)

    private fun BrowserViewModel.search(intent: SearchIntent) = send(PaneIntent.Search(intent))

    private fun TestScope.type(
        viewModel: BrowserViewModel,
        text: String,
    ) {
        viewModel.search(SearchIntent.Type(text))
        advanceTimeBy(SETTLED)
    }

    private fun TestScope.searching(text: String = "song"): BrowserViewModel =
        viewModel().also {
            it.search(SearchIntent.Open(from = home))
            type(it, text)
        }

    private val BrowserViewModel.names get() = tab.rows.map { it.entry.name }

    private fun BrowserViewModel.row(name: String): LocatedEntry = tab.rows.single { it.entry.name == name }

    private fun BrowserViewModel.select(vararg names: String) =
        names.forEach { name -> send(row(name).run { PaneIntent.Mark(entry, from = folder) }) }

    private fun BrowserViewModel.act(
        action: SelectionAction,
        on: LocatedEntry? = null,
    ) = send(PaneIntent.Act(action, from = on?.folder ?: tab.folder, entry = on?.entry))

    private fun BrowserViewModel.openRow(
        name: String,
        leaving: ScrollAnchor? = null,
    ) = send(row(name).run { PaneIntent.OpenEntry(entry, from = folder, leaving = leaving) })

    private val songB = live.child("song b.mp3")
    private val songA = music.child("Song A.mp3")

    @Test
    fun `an open search shows no rows until a name is typed`() =
        test {
            val viewModel = searching(text = " ")

            assertEquals(emptyList<String>(), viewModel.names)
            assertTrue(viewModel.tab.hasNoRows)
            assertFalse(viewModel.tab.isLoading)
        }

    @Test
    fun `the results replace the rows, each with its folder`() =
        test {
            val viewModel = searching()

            assertEquals(listOf("song list.txt", "Song A.mp3", "Songs", "song b.mp3", "song c.mp3"), viewModel.names)
            assertEquals(live, viewModel.row("song b.mp3").folder)
            assertFalse(viewModel.tab.search!!.running)
        }

    @Test
    fun `quick typing is one search, and results that no longer fit go at once`() =
        test {
            val viewModel = searching()
            viewModel.select("song b.mp3", "Song A.mp3")

            viewModel.search(SearchIntent.Type("song b"))

            assertEquals(listOf("song b.mp3"), viewModel.names)
            assertEquals(setOf(songB.key), viewModel.tab.selection)
            assertTrue(viewModel.tab.search!!.running)
            val calls = provider.listCalls
            listOf("r", "ra", "rac", "racer").forEach { viewModel.search(SearchIntent.Type(it)) }
            advanceTimeBy(SETTLED)
            assertEquals(listOf("racer.gba"), viewModel.names)
            assertEquals("one walk over the five folders", calls + 5, provider.listCalls)
        }

    @Test
    fun `a space after the name does not start the search again`() =
        test {
            val viewModel = searching()

            viewModel.search(SearchIntent.Type("Song "))

            assertEquals("Song ", viewModel.tab.search?.text)
            assertFalse(viewModel.tab.search!!.running)
            assertEquals(5, viewModel.names.size)
        }

    @Test
    fun `All storage widens the search, and turning it off narrows it again`() =
        test {
            mountCard("card song.mp3")
            val viewModel = searching()

            viewModel.search(SearchIntent.Widen(everywhere = true))
            advanceTimeBy(SETTLED)
            assertTrue("card song.mp3" in viewModel.names)
            assertEquals(6, viewModel.names.size)

            viewModel.search(SearchIntent.Widen(everywhere = false))
            assertFalse("card song.mp3" in viewModel.names)
        }

    @Test
    fun `Back clears the selection, then closes the search, and the folder is as it was`() =
        test {
            val viewModel = viewModel()
            val place = ScrollAnchor(focusedRow = "row", firstVisibleRow = "row")
            viewModel.search(SearchIntent.Open(from = home, leaving = place))
            type(viewModel, "song")
            viewModel.select("song b.mp3")

            viewModel.send(PaneIntent.Back)
            assertNotNull(viewModel.tab.search)
            assertTrue(viewModel.tab.selection.isEmpty())
            viewModel.send(PaneIntent.Back)

            assertNull(viewModel.tab.search)
            assertEquals(listOf("Music", "ROMs", "song list.txt"), viewModel.names)
            assertEquals(place, viewModel.tab.anchor)
            assertFalse(viewModel.tab.canGoBack)
        }

    /** Types a name, and stops in the middle of the search: [next] is what the user does then. */
    private fun TestScope.interrupted(
        viewModel: BrowserViewModel,
        next: () -> Unit,
    ) {
        viewModel.search(SearchIntent.Open(from = home))
        viewModel.search(SearchIntent.Type("song"))
        val reading = provider.stallNext(FsCall.List)
        advanceTimeBy(SETTLED)
        assertTrue(viewModel.tab.search!!.running)
        val calls = provider.listCalls
        next()
        reading.release()
        advanceTimeBy(PaneSearches.TYPING_PAUSE.inWholeMilliseconds)
        assertEquals("folders read by the old search", calls, provider.listCalls)
    }

    @Test
    fun `Back stops the search, which reads no more folders`() =
        test {
            val viewModel = viewModel()

            interrupted(viewModel) { viewModel.send(PaneIntent.Back) }
            advanceTimeBy(SETTLED)

            assertNull(viewModel.tab.search)
            assertEquals(listOf("Music", "ROMs", "song list.txt"), viewModel.names)
        }

    @Test
    fun `a new letter stops the search before, which reads no more folders`() =
        test {
            val viewModel = viewModel()

            interrupted(viewModel) { viewModel.search(SearchIntent.Type("song b")) }
            advanceTimeBy(SETTLED)

            assertEquals(listOf("song b.mp3"), viewModel.names)
        }

    @Test
    fun `selected results stay selected while a wider search has not come to them yet`() =
        test {
            val viewModel = searching()
            viewModel.select("song b.mp3", "song c.mp3")
            val before = viewModel.names
            val stalls = List(2) { provider.stallNext(FsCall.List) }
            stalls.first().release()

            viewModel.search(SearchIntent.Widen(everywhere = true))
            advanceTimeBy(SETTLED)
            assertTrue(viewModel.tab.search!!.running)
            assertEquals(before, viewModel.names)
            assertEquals(2, viewModel.tab.selection.size)
            stalls.last().release()
            advanceTimeBy(SETTLED)

            assertFalse(viewModel.tab.search!!.running)
            assertEquals(2, viewModel.tab.selection.size)
        }

    @Test
    fun `selected results stay selected when the search starts again for hidden files`() =
        test {
            val viewModel = searching()
            viewModel.select("song b.mp3", "song c.mp3")
            val stalls = List(3) { provider.stallNext(FsCall.List) }

            viewModel.send(PaneIntent.ShowHidden(show = true))
            stalls.take(2).forEach { it.release() }
            advanceTimeBy(SETTLED)
            assertTrue(viewModel.tab.search!!.running)
            assertEquals(2, viewModel.tab.selection.size)
            stalls.last().release()
            advanceTimeBy(SETTLED)

            assertEquals(2, viewModel.tab.selection.size)
        }

    @Test
    fun `the open place chosen again closes the search in it`() =
        test {
            val viewModel = searching()

            viewModel.onIntent(BrowserIntent.OpenPlace(home.volume, leaving = null))

            assertNull(viewModel.tab.search)
            assertEquals(listOf("Music", "ROMs", "song list.txt"), viewModel.names)
        }

    @Test
    fun `a dialog about a result goes with the card it is on`() =
        test {
            mountCard("card song.mp3")
            val viewModel = searching()
            viewModel.search(SearchIntent.Widen(everywhere = true))
            advanceTimeBy(SETTLED)
            viewModel.act(SelectionAction.Rename, on = viewModel.row("card song.mp3"))
            assertNotNull(viewModel.state.value.naming)

            volumes.unmount(card.id)
            advanceTimeBy(SETTLED)
            assertNull(viewModel.state.value.naming)

            mountCard("card song.mp3")
            advanceTimeBy(SETTLED)
            viewModel.act(SelectionAction.DeleteForever, on = viewModel.row("card song.mp3"))
            assertNotNull(viewModel.state.value.deleting)
            volumes.unmount(card.id)
            advanceTimeBy(SETTLED)
            assertNull(viewModel.state.value.deleting)
        }

    @Test
    fun `Back from a folder opened in the results returns to them and to its row`() =
        test {
            val viewModel = searching()
            val place = ScrollAnchor(focusedRow = "row", firstVisibleRow = "row")

            viewModel.openRow("Songs", leaving = place)
            assertEquals(live.child("Songs"), viewModel.tab.folder)
            assertEquals(listOf("song c.mp3"), viewModel.names)
            viewModel.send(PaneIntent.Back)

            assertEquals(home, viewModel.tab.folder)
            assertEquals(5, viewModel.names.size)
            assertEquals(place, viewModel.tab.anchor)
            advanceTimeBy(SETTLED)
            assertEquals(5, viewModel.names.size)
            assertFalse(viewModel.tab.search!!.running)
        }

    @Test
    fun `Show in folder opens the folder of a result at its row`() =
        test {
            val viewModel = searching()

            viewModel.act(SelectionAction.ShowInFolder, on = viewModel.row("song b.mp3"))

            assertEquals(live, viewModel.tab.folder)
            assertEquals("song b.mp3", viewModel.tab.reveal)
            viewModel.send(PaneIntent.Back)
            assertEquals("song", viewModel.tab.search?.text)
        }

    @Test
    fun `Copy takes results from several folders, and Paste copies those that are still there`() =
        test {
            val viewModel = searching()
            viewModel.select("song b.mp3", "Song A.mp3")

            viewModel.act(SelectionAction.Copy)
            assertEquals(
                110L,
                viewModel.state.value.shell.clipboard
                    ?.fileBytes,
            )
            assertNull(
                viewModel.state.value.shell.clipboard
                    ?.from,
            )
            provider.delete(songA)
            viewModel.send(PaneIntent.Back)
            viewModel.open("ROMs")
            viewModel.onIntent(BrowserIntent.Clipboard(ClipboardIntent.Paste(into = home.child("ROMs"))))

            assertEquals(listOf(JobRequest(JobKind.Copy, listOf(songB), home.child("ROMs"))), jobs.enqueued)
        }

    @Test
    fun `Move takes results from several folders to the other pane`() =
        test {
            val viewModel = viewModel()
            viewModel.onIntent(BrowserIntent.WindowChanged(handheld))
            assertEquals(PaneLayout.Dual, viewModel.state.value.shell.layout)
            viewModel.search(SearchIntent.Open(from = home))
            type(viewModel, "song")
            viewModel.select("song b.mp3", "Song A.mp3")

            viewModel.act(SelectionAction.Move)

            assertEquals(listOf(JobRequest(JobKind.Move, listOf(songA, songB), home)), jobs.enqueued)
            assertTrue(viewModel.tab.selection.isEmpty())
        }

    @Test
    fun `Delete takes results from several folders`() =
        test {
            val viewModel = searching()
            viewModel.select("song b.mp3", "Song A.mp3")

            viewModel.act(SelectionAction.Delete)

            assertEquals(listOf(JobRequest(JobKind.Trash, listOf(songA, songB))), jobs.enqueued)
        }

    @Test
    fun `Share hands over results from several folders, and leaves them unselected`() =
        test {
            val viewModel = searching()
            viewModel.select("song b.mp3", "Song A.mp3")

            viewModel.act(SelectionAction.Share)
            val sharing = viewModel.state.value.sharing!!
            assertEquals(listOf(songA, songB), sharing.what.paths)
            viewModel.onIntent(BrowserIntent.FilesShared(sharing.id, problem = null))

            assertTrue(viewModel.tab.selection.isEmpty())
        }

    @Test
    fun `a result inside a selected folder goes with the folder, not twice`() =
        test {
            val viewModel = searching()
            viewModel.select("song c.mp3", "Songs")

            viewModel.act(SelectionAction.DeleteForever)
            viewModel.onIntent(BrowserIntent.Delete(DeleteIntent.Confirm))

            assertEquals(listOf(JobRequest(JobKind.Delete, listOf(live.child("Songs")))), jobs.enqueued)
            assertTrue(viewModel.tab.selection.isEmpty())
        }

    @Test
    fun `Rename changes the result in its own folder, and the search stays`() =
        test {
            val viewModel = searching()
            viewModel.act(SelectionAction.Rename, on = viewModel.row("song b.mp3"))
            assertEquals(
                live,
                viewModel.state.value.naming
                    ?.folder,
            )

            viewModel.onIntent(BrowserIntent.Naming(NameIntent.Edit("song z.mp3")))
            viewModel.onIntent(BrowserIntent.Naming(NameIntent.Confirm))
            advanceTimeBy(SETTLED)

            assertEquals(listOf(JobRequest(JobKind.Rename, listOf(songB), newName = "song z.mp3")), jobs.enqueued)
            assertNotNull(viewModel.tab.search)
            assertNull(viewModel.tab.reveal)
        }

    @Test
    fun `results on a card that is pulled go, and a message says so`() =
        test {
            mountCard("card song.mp3")
            val viewModel = searching()
            viewModel.search(SearchIntent.Widen(everywhere = true))
            advanceTimeBy(SETTLED)
            viewModel.select("card song.mp3", "Song A.mp3")

            volumes.unmount(card.id)
            advanceTimeBy(SETTLED)

            assertEquals(5, viewModel.names.size)
            assertEquals(setOf(songA.key), viewModel.tab.selection)
            assertEquals(
                BrowserMessage.Kind.ResultsRemoved,
                viewModel.state.value.message
                    ?.kind,
            )
        }

    @Test
    fun `a tap from before the search is dropped`() =
        test {
            val viewModel = viewModel()
            val racer = LocatedEntry(home.child("ROMs"), file("racer.gba"))
            viewModel.search(SearchIntent.Open(from = music))
            assertNull(viewModel.tab.search)
            viewModel.search(SearchIntent.Open(from = home))
            type(viewModel, "song")

            viewModel.send(PaneIntent.Mark(racer.entry, from = racer.folder))

            assertTrue(viewModel.tab.selection.isEmpty())
        }

    @Test
    fun `each pane has its own search`() =
        test {
            val viewModel = viewModel()
            viewModel.onIntent(BrowserIntent.WindowChanged(handheld))
            listOf(PaneId.Left to "song b", PaneId.Right to "racer").forEach { (pane, text) ->
                viewModel.onIntent(BrowserIntent.Pane(pane, PaneIntent.Search(SearchIntent.Open(from = home))))
                viewModel.onIntent(BrowserIntent.Pane(pane, PaneIntent.Search(SearchIntent.Type(text))))
            }
            advanceTimeBy(SETTLED)

            val found =
                viewModel.state.value.panes
                    .mapValues { (_, pane) -> pane.tab.rows.map { it.entry.name } }
            assertEquals(mapOf(PaneId.Left to listOf("song b.mp3"), PaneId.Right to listOf("racer.gba")), found)
        }

    private companion object {
        const val SETTLED = 1_000L
    }
}
