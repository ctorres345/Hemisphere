package io.github.ctorres345.hemisphere.feature.browser.clipboard

import android.database.SQLException
import io.github.ctorres345.hemisphere.core.fs.testing.FsCall
import io.github.ctorres345.hemisphere.core.fs.testing.InMemoryProvider
import io.github.ctorres345.hemisphere.core.fs.testing.file
import io.github.ctorres345.hemisphere.core.fs.testing.folder
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobRequest
import io.github.ctorres345.hemisphere.core.model.PaneLayout
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.model.root
import io.github.ctorres345.hemisphere.feature.browser.BrowserIntent
import io.github.ctorres345.hemisphere.feature.browser.BrowserMessage
import io.github.ctorres345.hemisphere.feature.browser.BrowserViewModel
import io.github.ctorres345.hemisphere.feature.browser.BrowserViewModelFixture
import io.github.ctorres345.hemisphere.feature.browser.locatedIn
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneId
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneIntent
import io.github.ctorres345.hemisphere.feature.browser.selection.SelectionAction
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** What Copy, Move, Paste and Clear do: the tray in Single, the other pane in Dual, and what is queued. */
class ClipboardReducerTest : BrowserViewModelFixture() {
    private val a = file("a.txt", size = 1_000)
    private val b = file("b.txt", size = 500)
    private val roms = folder("ROMs")
    private val romsPath = home.child("ROMs")

    @Before
    fun fillHome() {
        provider.addFolder(home, folder("Music"), roms, a, b)
        provider.addFolder(music, folder("Live"))
        provider.addFolder(romsPath, folder("GBA"))
    }

    private val BrowserViewModel.tray get() = state.value.shell.clipboard

    private val BrowserViewModel.notice
        get() = (state.value.message?.kind as? BrowserMessage.Kind.Clipboard)?.notice

    private fun BrowserViewModel.select(vararg entries: Entry) {
        send(PaneIntent.LongPress(entries.first(), from = tab.folder))
        entries.drop(1).forEach { send(PaneIntent.OpenEntry(it, from = tab.folder, leaving = null)) }
    }

    private fun BrowserViewModel.act(
        action: SelectionAction,
        entry: Entry? = null,
    ) = send(PaneIntent.Act(action, from = tab.folder, entry = entry))

    private fun BrowserViewModel.paste(into: FsPath = tab.folder) =
        onIntent(BrowserIntent.Clipboard(ClipboardIntent.Paste(into)))

    private fun BrowserViewModel.clear() = onIntent(BrowserIntent.Clipboard(ClipboardIntent.Clear))

    private fun dualWithLeftOnHome(rightOpens: Entry? = null): BrowserViewModel =
        viewModel().apply {
            onIntent(BrowserIntent.WindowChanged(handheld))
            if (rightOpens != null) {
                onIntent(
                    BrowserIntent.Pane(PaneId.Right, PaneIntent.OpenEntry(rightOpens, from = home, leaving = null)),
                )
            }
            assertEquals(PaneLayout.Dual, state.value.shell.layout)
        }

    private fun refused(
        action: ClipboardAction,
        reason: ClipboardRefusal,
    ) = ClipboardNotice.Refused(action, reason)

    @Test
    fun `Copy fills the tray, clears the selection and queues nothing`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()
            viewModel.select(a, b)

            viewModel.act(SelectionAction.Copy)

            assertEquals(Clipboard(ClipboardAction.Copy, listOf(a, b).locatedIn(home)), viewModel.tray)
            assertEquals(1_500L, viewModel.tray?.fileBytes)
            assertTrue(viewModel.tab.selection.isEmpty())
            assertEquals(ClipboardNotice.Filled(2), viewModel.notice)
            assertTrue(jobs.enqueued.isEmpty())
        }

    @Test
    fun `a folder on the tray has no size`() {
        assertNull(Clipboard(ClipboardAction.Copy, listOf(a, roms).locatedIn(home)).fileBytes)
    }

    @Test
    fun `the tray stays from folder to folder and Paste copies into the one open`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()
            viewModel.select(a, b)
            viewModel.act(SelectionAction.Copy)
            viewModel.open("ROMs")
            viewModel.open("GBA")
            viewModel.send(PaneIntent.Back)
            assertEquals(2, viewModel.tray?.items?.size)

            viewModel.paste()

            val sources = listOf(home.child("a.txt"), home.child("b.txt"))
            assertEquals(listOf(JobRequest(JobKind.Copy, sources, romsPath)), jobs.enqueued)
            assertNull(viewModel.tray)
            assertEquals(ClipboardNotice.Queued(ClipboardAction.Copy, 2, "ROMs", skipped = 0), viewModel.notice)
        }

    @Test
    fun `Move from a row's menu takes that row alone and pastes a move`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()
            viewModel.select(b)
            viewModel.act(SelectionAction.Move, entry = a)
            assertEquals(1, viewModel.tab.selection.size)
            viewModel.send(PaneIntent.ClearSelection)
            viewModel.open("ROMs")

            viewModel.paste()

            assertEquals(listOf(JobRequest(JobKind.Move, listOf(home.child("a.txt")), romsPath)), jobs.enqueued)
        }

    @Test
    fun `Clear empties the tray and queues nothing`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()
            viewModel.act(SelectionAction.Copy, entry = a)

            viewModel.clear()
            viewModel.paste()

            assertNull(viewModel.tray)
            assertTrue(jobs.enqueued.isEmpty())
        }

    @Test
    fun `Paste into the folder the items are in copies them there`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()
            viewModel.act(SelectionAction.Copy, entry = a)

            viewModel.paste()

            assertEquals(listOf(JobRequest(JobKind.Copy, listOf(home.child("a.txt")), home)), jobs.enqueued)
        }

    @Test
    fun `a Paste tapped before the folder changed is dropped`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()
            viewModel.act(SelectionAction.Copy, entry = a)
            viewModel.open("ROMs")

            viewModel.paste(into = home)

            assertTrue(jobs.enqueued.isEmpty())
            assertEquals(1, viewModel.tray?.items?.size)
        }

    @Test
    fun `paste skips items deleted since and says how many`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()
            viewModel.select(a, b, roms)
            viewModel.act(SelectionAction.Copy)
            viewModel.open("Music")
            provider.addFolder(home, folder("Music"), b)

            viewModel.paste()

            assertEquals(listOf(JobRequest(JobKind.Copy, listOf(home.child("b.txt")), music)), jobs.enqueued)
            assertEquals(ClipboardNotice.Queued(ClipboardAction.Copy, 1, "Music", skipped = 2), viewModel.notice)
        }

    @Test
    fun `when every item is gone nothing is queued and the tray empties`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()
            viewModel.act(SelectionAction.Move, entry = a)
            viewModel.open("Music")
            provider.addFolder(home, folder("Music"))

            viewModel.paste()

            assertTrue(jobs.enqueued.isEmpty())
            assertNull(viewModel.tray)
            assertEquals(refused(ClipboardAction.Move, ClipboardRefusal.Gone), viewModel.notice)
        }

    @Test
    fun `when the folder they came from cannot be read, nothing is called deleted and the tray stays`() =
        runTest(main.dispatcher) {
            val card = Volume(VolumeId("sd"), "SD card", Volume.Kind.SdCard)
            volumes.mount(card, InMemoryProvider().apply { addFolder(card.root(), a) })
            val viewModel = viewModel()
            viewModel.onIntent(BrowserIntent.OpenPlace(card.root(), leaving = null))
            viewModel.act(SelectionAction.Copy, entry = a)
            volumes.unmount(card.id)

            viewModel.paste()

            val reason = ClipboardRefusal.Unreadable(FsError.VolumeUnavailable)
            assertEquals(refused(ClipboardAction.Copy, reason), viewModel.notice)
            assertEquals(1, viewModel.tray?.items?.size)
            assertTrue(jobs.enqueued.isEmpty())
        }

    @Test
    fun `a second Paste while the first is checked queues one job, and Clear stops it`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()
            viewModel.act(SelectionAction.Copy, entry = a)
            viewModel.open("ROMs")
            val first = provider.stallNext(FsCall.List)
            viewModel.paste()
            viewModel.paste()
            first.release()
            assertEquals(1, jobs.enqueued.size)

            viewModel.send(PaneIntent.Back)
            viewModel.act(SelectionAction.Copy, entry = b)
            val second = provider.stallNext(FsCall.List)
            viewModel.paste()
            viewModel.clear()
            second.release()

            assertEquals(1, jobs.enqueued.size)
            assertNull(viewModel.tray)
        }

    @Test
    fun `items copied while a paste is checked stay on the tray`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()
            viewModel.act(SelectionAction.Copy, entry = a)
            val check = provider.stallNext(FsCall.List)
            viewModel.paste()

            viewModel.act(SelectionAction.Copy, entry = b)
            check.release()

            assertEquals(1, jobs.enqueued.size)
            assertEquals(listOf(b).locatedIn(home), viewModel.tray?.items)
        }

    @Test
    fun `in Dual Copy and Move go straight to the other pane`() =
        runTest(main.dispatcher) {
            val viewModel = dualWithLeftOnHome(rightOpens = roms)
            viewModel.select(a, b)

            viewModel.act(SelectionAction.Copy)

            val sources = listOf(home.child("a.txt"), home.child("b.txt"))
            assertEquals(listOf(JobRequest(JobKind.Copy, sources, romsPath)), jobs.enqueued)
            assertEquals(ClipboardNotice.Queued(ClipboardAction.Copy, 2, "ROMs", skipped = 0), viewModel.notice)
            assertNull(viewModel.tray)
            assertTrue(viewModel.tab.selection.isEmpty())

            viewModel.act(SelectionAction.Move, entry = b)
            assertEquals(JobRequest(JobKind.Move, listOf(home.child("b.txt")), romsPath), jobs.enqueued.last())
        }

    @Test
    fun `the tray keeps its items while Dual copies the same ones`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()
            viewModel.act(SelectionAction.Copy, entry = a)
            val waiting = viewModel.tray
            viewModel.onIntent(BrowserIntent.WindowChanged(handheld))

            viewModel.act(SelectionAction.Copy, entry = a)

            assertEquals(1, jobs.enqueued.size)
            assertEquals(Clipboard(ClipboardAction.Copy, listOf(a).locatedIn(home)), waiting)
            assertEquals(waiting, viewModel.tray)
        }

    @Test
    fun `in Dual the right pane sends to the left one`() =
        runTest(main.dispatcher) {
            val viewModel = dualWithLeftOnHome(rightOpens = roms)
            viewModel.onIntent(BrowserIntent.Activate(PaneId.Right))
            val copy = PaneIntent.Act(SelectionAction.Copy, from = romsPath, entry = folder("GBA"))

            viewModel.onIntent(BrowserIntent.Pane(PaneId.Right, copy))

            assertEquals(listOf(JobRequest(JobKind.Copy, listOf(romsPath.child("GBA")), home)), jobs.enqueued)
        }

    @Test
    fun `a folder moved into itself is refused with a message, makes no job and stays selected`() =
        runTest(main.dispatcher) {
            val viewModel = dualWithLeftOnHome(rightOpens = roms)
            viewModel.select(roms, a)

            viewModel.act(SelectionAction.Move)

            assertTrue(jobs.enqueued.isEmpty())
            assertEquals(refused(ClipboardAction.Move, ClipboardRefusal.IntoItself), viewModel.notice)
            assertEquals(2, viewModel.tab.selection.size)
        }

    @Test
    fun `a refused paste keeps the tray, so another folder can be tried`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()
            viewModel.act(SelectionAction.Move, entry = roms)
            viewModel.paste()
            assertEquals(refused(ClipboardAction.Move, ClipboardRefusal.AlreadyThere), viewModel.notice)

            viewModel.open("ROMs")
            viewModel.open("GBA")
            viewModel.paste()
            assertEquals(refused(ClipboardAction.Move, ClipboardRefusal.IntoItself), viewModel.notice)

            viewModel.send(PaneIntent.Back)
            viewModel.send(PaneIntent.Back)
            viewModel.open("Music")
            jobs.refuseNext = true
            viewModel.paste()
            assertEquals(refused(ClipboardAction.Move, ClipboardRefusal.InUse), viewModel.notice)
            assertTrue(jobs.enqueued.isEmpty())

            viewModel.paste()
            assertEquals(listOf(JobRequest(JobKind.Move, listOf(romsPath), music)), jobs.enqueued)
        }

    @Test
    fun `nothing goes into a folder Android keeps private`() =
        runTest(main.dispatcher) {
            val android = home.child("Android")
            val data = folder("data")
            provider.addFolder(home, folder("Android"), a)
            provider.addFolder(android, data)
            val viewModel = dualWithLeftOnHome(rightOpens = folder("Android"))
            val openData = PaneIntent.OpenEntry(data, from = android, leaving = null)
            viewModel.onIntent(BrowserIntent.Pane(PaneId.Right, openData))

            viewModel.act(SelectionAction.Copy, entry = a)
            assertEquals(refused(ClipboardAction.Copy, ClipboardRefusal.Private), viewModel.notice)

            assertTrue(jobs.enqueued.isEmpty())
        }

    @Test
    fun `a folder Android keeps private does not go on the tray`() =
        runTest(main.dispatcher) {
            val android = folder("Android")
            val data = folder("data")
            provider.addFolder(home, android)
            provider.addFolder(home.child("Android"), data)
            val viewModel = viewModel()
            viewModel.open("Android")

            viewModel.act(SelectionAction.Copy, entry = data)

            assertNull(viewModel.tray)
            assertEquals(refused(ClipboardAction.Copy, ClipboardRefusal.Private), viewModel.notice)
        }

    @Test
    fun `a job the queue cannot save is refused and stays on the tray`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()
            viewModel.act(SelectionAction.Move, entry = a)
            val waiting = viewModel.tray
            viewModel.open("Music")
            jobs.failNext = SQLException("disk full")

            viewModel.paste()

            assertEquals(refused(ClipboardAction.Move, ClipboardRefusal.NotSaved), viewModel.notice)
            assertEquals(waiting, viewModel.tray)
            assertTrue(jobs.enqueued.isEmpty())
        }
}
