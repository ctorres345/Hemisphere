package io.github.ctorres345.hemisphere.feature.browser.archive

import io.github.ctorres345.hemisphere.core.fs.testing.InMemoryProvider
import io.github.ctorres345.hemisphere.core.fs.testing.file
import io.github.ctorres345.hemisphere.core.fs.testing.folder
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.PaneLayout
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.model.insideArchive
import io.github.ctorres345.hemisphere.core.model.root
import io.github.ctorres345.hemisphere.feature.browser.BrowserIntent
import io.github.ctorres345.hemisphere.feature.browser.BrowserMessage
import io.github.ctorres345.hemisphere.feature.browser.BrowserViewModel
import io.github.ctorres345.hemisphere.feature.browser.BrowserViewModelFixture
import io.github.ctorres345.hemisphere.feature.browser.breadcrumbs.crumbsOf
import io.github.ctorres345.hemisphere.feature.browser.clipboard.ClipboardIntent
import io.github.ctorres345.hemisphere.feature.browser.clipboard.ClipboardNotice
import io.github.ctorres345.hemisphere.feature.browser.clipboard.ClipboardRefusal
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneId
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneIntent
import io.github.ctorres345.hemisphere.feature.browser.pane.SavedPanes
import io.github.ctorres345.hemisphere.feature.browser.pane.ScrollAnchor
import io.github.ctorres345.hemisphere.feature.browser.search.SearchIntent
import io.github.ctorres345.hemisphere.feature.browser.selection.SelectionAction
import io.github.ctorres345.hemisphere.feature.browser.selection.actionTarget
import io.github.ctorres345.hemisphere.feature.browser.selection.rowActions
import io.github.ctorres345.hemisphere.feature.browser.selection.selectionSummary
import io.github.ctorres345.hemisphere.feature.browser.tabs.TabIntent
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Looking inside an archive in a pane (HEM-134): what opens it, what cannot be done there, and how it ends. */
@OptIn(ExperimentalCoroutinesApi::class) // advanceUntilIdle
@RunWith(RobolectricTestRunner::class) // Android's file types, and saved panes are a Bundle.
@Config(sdk = [34])
class LookInsideTest : BrowserViewModelFixture() {
    private val zip = home.child("games.zip")
    private val inside = zip.insideArchive()
    private val saves = inside.child("saves")

    @Before
    fun fill() {
        provider.addFolder(home, folder("Music"), file("disc.iso"), file("games.zip"))
        provider.addFolder(inside, folder("saves"), file("inner.zip"), file("read.me"))
        provider.addFolder(saves, file("one.sav"))
    }

    private val BrowserViewModel.names get() = tab.listing.entries.map { it.name }

    private val BrowserViewModel.message get() =
        state.value.message
            ?.kind

    private fun BrowserViewModel.act(
        action: SelectionAction,
        on: Entry? = null,
    ) = send(PaneIntent.Act(action, from = tab.folder, entry = on))

    private fun BrowserViewModel.select(entry: Entry) = send(PaneIntent.LongPress(entry, from = tab.folder))

    private fun lookingInside() = viewModel().apply { open("games.zip") }

    @Test
    fun `a tap on an archive shows what is inside, folder by folder`() =
        runTest(main.dispatcher) {
            val viewModel = lookingInside()

            assertEquals(inside, viewModel.tab.folder)
            assertEquals(listOf("saves", "inner.zip", "read.me"), viewModel.names)
            assertEquals("games.zip", viewModel.state.value.nameOf(inside))
            assertNull(viewModel.state.value.opening)

            viewModel.open("saves")
            assertEquals(listOf("one.sav"), viewModel.names)
        }

    @Test
    fun `back from the top of an archive returns to its folder, where the user left it`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()
            val row =
                viewModel.tab.listing.entries
                    .single { it.name == "games.zip" }
            val place = ScrollAnchor("entry:File:name:games.zip", "entry:Folder:name:Music", 3)
            viewModel.send(PaneIntent.OpenEntry(row, from = home, leaving = place))

            viewModel.send(PaneIntent.Back)

            assertEquals(home, viewModel.tab.folder)
            assertEquals(place, viewModel.tab.anchor)
        }

    @Test
    fun `the image of a disc opens in another app, and its menu looks inside`() =
        runTest(main.dispatcher) {
            val disc = file("disc.iso")
            provider.addFolder(home.child("disc.iso").insideArchive(), file("SYSTEM.CNF"))
            val viewModel = viewModel()

            viewModel.open("disc.iso")
            assertEquals(home, viewModel.tab.folder)
            assertEquals(
                home.child("disc.iso"),
                viewModel.state.value.opening
                    ?.file
                    ?.path,
            )

            viewModel.act(SelectionAction.LookInside, on = disc)
            assertEquals(listOf("SYSTEM.CNF"), viewModel.names)
            val offering =
                listOf(disc, file("games.zip"), folder("a.iso")).filter {
                    SelectionAction.LookInside in it.rowActions(found = false)
                }
            assertEquals(listOf(disc), offering)
        }

    @Test
    fun `a file inside opens in another app, and so does an archive in an archive`() =
        runTest(main.dispatcher) {
            val viewModel = lookingInside()
            for (name in listOf("read.me", "inner.zip")) {
                viewModel.open(name)

                assertEquals(
                    inside.child(name),
                    viewModel.state.value.opening
                        ?.file
                        ?.path,
                )
                assertEquals(BrowserMessage.Kind.Unpacking, viewModel.message)
                assertEquals(inside, viewModel.tab.folder)
            }
        }

    @Test
    fun `nothing that changes an archive is offered inside it`() =
        runTest(main.dispatcher) {
            val reading =
                listOf(
                    SelectionAction.OpenInNewTab,
                    SelectionAction.OpenWith,
                    SelectionAction.OpenAs,
                    SelectionAction.Copy,
                    SelectionAction.Share,
                    SelectionAction.Details,
                )
            val offered =
                listOf(folder("a"), file("b.zip"), file("c.iso"), file("d"))
                    .flatMap { it.rowActions(found = false, readOnly = true) }
                    .toSet()
            assertEquals(reading.toSet(), offered)

            val viewModel = lookingInside()
            viewModel.select(file("inner.zip"))
            val summary = viewModel.tab.selectionSummary()
            val allowed = SelectionAction.entries.filter(summary::allows)
            assertEquals(listOf(SelectionAction.Copy, SelectionAction.Share, SelectionAction.Details), allowed)
        }

    @Test
    fun `a change asked for inside an archive is dropped`() =
        runTest(main.dispatcher) {
            val viewModel = lookingInside()
            val before = viewModel.state.value

            (SelectionAction.entries - READING).forEach { viewModel.act(it, on = file("inner.zip")) }
            viewModel.send(PaneIntent.NewEntry(Entry.Kind.Folder, from = inside, suggestion = "New"))
            viewModel.open("saves")
            viewModel.send(PaneIntent.AddBookmark(saves))
            viewModel.send(PaneIntent.Back)
            advanceUntilIdle()

            assertEquals(before, viewModel.state.value)
            assertEquals(emptyList<Any>(), jobs.enqueued)
        }

    @Test
    fun `files copied inside an archive are pasted outside, but nothing is pasted into it`() =
        runTest(main.dispatcher) {
            val viewModel = lookingInside()
            viewModel.act(SelectionAction.Copy, on = folder("saves"))

            viewModel.onIntent(BrowserIntent.Clipboard(ClipboardIntent.Paste(into = inside)))
            advanceUntilIdle()
            assertEquals(ClipboardRefusal.IntoArchive, viewModel.refusal())
            assertEquals(emptyList<Any>(), jobs.enqueued)

            viewModel.send(PaneIntent.Back)
            viewModel.onIntent(BrowserIntent.Clipboard(ClipboardIntent.Paste(into = home)))
            advanceUntilIdle()
            val job = jobs.enqueued.single()
            assertEquals(Triple(JobKind.Copy, listOf(saves), home), Triple(job.kind, job.roots, job.destination))
        }

    private fun BrowserViewModel.refusal() =
        ((message as? BrowserMessage.Kind.Clipboard)?.notice as? ClipboardNotice.Refused)?.reason

    @Test
    fun `the other pane takes copies from an archive and gives it none`() =
        runTest(main.dispatcher) {
            val viewModel = lookingInside()
            viewModel.onIntent(BrowserIntent.WindowChanged(handheld))
            assertEquals(PaneLayout.Dual, viewModel.state.value.shell.layout)

            viewModel.act(SelectionAction.Copy, on = folder("saves"))
            advanceUntilIdle()
            assertEquals(home, jobs.enqueued.single().destination)

            val music = PaneIntent.Act(SelectionAction.Move, from = home, entry = folder("Music"))
            viewModel.onIntent(BrowserIntent.Pane(PaneId.Right, music))
            advanceUntilIdle()
            assertEquals(1, jobs.enqueued.size)
            assertEquals(ClipboardRefusal.IntoArchive, viewModel.refusal())
        }

    @Test
    fun `an archive that is moved while it is open sends its panes home with a message`() =
        runTest(main.dispatcher) {
            val viewModel = lookingInside()
            viewModel.open("saves")

            provider.addFolder(home, folder("Music"))
            advanceUntilIdle()

            assertEquals(listOf(home), viewModel.tab.backStack)
            assertEquals(listOf("Music"), viewModel.names)
            assertEquals(BrowserMessage.Kind.ArchiveGone, viewModel.message)
        }

    @Test
    fun `an archive on a card that is pulled sends its pane home with a message`() =
        runTest(main.dispatcher) {
            val card = Volume(VolumeId("1234-ABCD"), "SD card", Volume.Kind.SdCard)
            val onCard = card.root().child("a.zip")
            val files = InMemoryProvider()
            files.addFolder(card.root(), file("a.zip"))
            files.addFolder(onCard.insideArchive(), file("x"))
            volumes.mount(card, files)
            val viewModel = viewModel()
            viewModel.onIntent(BrowserIntent.OpenPlace(card.root(), leaving = null))
            viewModel.open("a.zip")
            assertEquals(listOf("x"), viewModel.names)

            volumes.unmount(card.id)
            advanceUntilIdle()

            assertEquals(listOf(home), viewModel.tab.backStack)
            assertEquals(BrowserMessage.Kind.VolumeRemoved, viewModel.message)
        }

    @Test
    fun `an archive that cannot be read says why and stays open`() =
        runTest(main.dispatcher) {
            provider.failNext(inside, FsError.Unsupported)

            val viewModel = lookingInside()

            assertEquals(inside, viewModel.tab.folder)
            assertEquals(FsError.Unsupported, viewModel.tab.error)
        }

    @Test
    fun `the path goes from the volume through the archive`() {
        val phone = Volume(home.volume, "Phone", Volume.Kind.Internal)

        val crumbs = crumbsOf(saves, phone)

        assertEquals(listOf("Phone", "games.zip", "saves"), crumbs.map { it.label })
        assertEquals(listOf<FsPath>(home, inside, saves), crumbs.map { it.folder })
    }

    @Test
    fun `a new tab opens the storage the archive is on`() =
        runTest(main.dispatcher) {
            val viewModel = lookingInside()

            viewModel.send(PaneIntent.Tab(TabIntent.New))

            assertEquals(home, viewModel.tab.folder)
        }

    @Test
    fun `a pane inside an archive is saved and restored`() =
        runTest(main.dispatcher) {
            val panes =
                lookingInside()
                    .apply { open("saves") }
                    .state.value.panes

            val restored = SavedPanes.restore(SavedPanes.save(panes))

            assertEquals(listOf(home, inside, saves), restored.getValue(PaneId.Left).tab.backStack)
        }

    private companion object {
        val READING =
            setOf(
                SelectionAction.OpenInNewTab,
                SelectionAction.OpenWith,
                SelectionAction.OpenAs,
                SelectionAction.ShowInFolder,
                SelectionAction.Copy,
                SelectionAction.Share,
            )
    }

    @Test
    fun `what a search on all storage finds outside the archive can be changed`() =
        runTest(main.dispatcher) {
            val viewModel = lookingInside()
            viewModel.send(PaneIntent.Search(SearchIntent.Open(from = inside)))
            viewModel.send(PaneIntent.Search(SearchIntent.Type("Music")))
            viewModel.send(PaneIntent.Search(SearchIntent.Widen(everywhere = true)))
            advanceUntilIdle()
            val music = viewModel.tab.rows.single()

            viewModel.send(PaneIntent.Mark(music.entry, from = home))
            assertTrue(viewModel.tab.selectionSummary().allows(SelectionAction.Delete))
            val target =
                viewModel.tab.actionTarget(PaneIntent.Act(SelectionAction.Rename, from = home, entry = music.entry))
            assertEquals(listOf(music), target?.items)
        }

    @Test
    fun `the message that a file is being unpacked goes when nothing waits for it`() =
        runTest(main.dispatcher) {
            val viewModel = lookingInside()
            viewModel.open("read.me")
            assertEquals(BrowserMessage.Kind.Unpacking, viewModel.message)
            viewModel.onIntent(BrowserIntent.FileOpened(viewModel.state.value.lastOpeningId, problem = null))
            assertNull(viewModel.message)

            viewModel.act(SelectionAction.Share, on = file("read.me"))
            assertEquals(BrowserMessage.Kind.Unpacking, viewModel.message)
            viewModel.send(PaneIntent.Back)
            assertNull(viewModel.message)
        }
}
