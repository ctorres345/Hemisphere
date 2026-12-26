package io.github.ctorres345.hemisphere.feature.browser.delete

import android.database.SQLException
import io.github.ctorres345.hemisphere.core.domain.files.NoTrashReason
import io.github.ctorres345.hemisphere.core.fs.testing.FsCall
import io.github.ctorres345.hemisphere.core.fs.testing.InMemoryProvider
import io.github.ctorres345.hemisphere.core.fs.testing.Stall
import io.github.ctorres345.hemisphere.core.fs.testing.file
import io.github.ctorres345.hemisphere.core.fs.testing.folder
import io.github.ctorres345.hemisphere.core.model.Capabilities
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.JobId
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobRequest
import io.github.ctorres345.hemisphere.core.model.JobStatus
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.model.root
import io.github.ctorres345.hemisphere.feature.browser.BrowserIntent
import io.github.ctorres345.hemisphere.feature.browser.BrowserMessage
import io.github.ctorres345.hemisphere.feature.browser.BrowserViewModel
import io.github.ctorres345.hemisphere.feature.browser.BrowserViewModelFixture
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneIntent
import io.github.ctorres345.hemisphere.feature.browser.selection.SelectionAction
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** What Delete, Delete forever, their dialog and Undo do, and what is queued. */
class DeleteReducerTest : BrowserViewModelFixture() {
    private val a = file("a.txt", size = 1_000)
    private val b = file("b.txt", size = 500)
    private val paths = listOf(home.child("a.txt"), home.child("b.txt"))

    @Before
    fun fillHome() {
        provider.addFolder(home, folder("Android"), folder("Music"), a, b)
        provider.addFolder(home.child("Android"), folder("data"))
        provider.addFolder(music, folder("Live"))
    }

    private val BrowserViewModel.notice
        get() = (state.value.message?.kind as? BrowserMessage.Kind.Delete)?.notice

    private val BrowserViewModel.dialog get() = state.value.deleting

    private fun BrowserViewModel.select(vararg entries: Entry) {
        send(PaneIntent.LongPress(entries.first(), from = tab.folder))
        entries.drop(1).forEach { send(PaneIntent.OpenEntry(it, from = tab.folder, leaving = null)) }
    }

    private fun BrowserViewModel.act(
        action: SelectionAction,
        entry: Entry? = null,
    ) = send(PaneIntent.Act(action, from = tab.folder, entry = entry))

    private fun BrowserViewModel.tell(intent: DeleteIntent) = onIntent(BrowserIntent.Delete(intent))

    private fun refused(
        reason: DeleteRefusal,
        undo: JobId? = null,
    ) = DeleteNotice.Refused(reason, undo)

    private fun BrowserViewModel.openCardWithoutTrash(): Volume {
        val card = Volume(VolumeId("card"), "Card", Volume.Kind.SdCard, capabilities = Capabilities(move = false))
        volumes.mount(card, InMemoryProvider().apply { addFolder(card.root(), a) })
        onIntent(BrowserIntent.OpenPlace(card.root(), leaving = null))
        assertEquals(card.root(), tab.folder)
        return card
    }

    /** Holds the next look for Trash in home until the returned stall is released. */
    private fun holdTrashLookup(findsTrash: Boolean): Stall {
        if (!findsTrash) provider.failNext(FsCall.CreateDirectory, FsError.AccessDenied)
        return provider.stallNext(FsCall.CreateDirectory)
    }

    @Test
    fun `Delete sends the selection to Trash, clears it and offers Undo`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()
            viewModel.select(a, b)

            viewModel.act(SelectionAction.Delete)

            assertEquals(listOf(JobRequest(JobKind.Trash, paths)), jobs.enqueued)
            assertEquals(DeleteNotice.Trashed(count = 2, job = JobId(1)), viewModel.notice)
            assertTrue(viewModel.tab.selection.isEmpty())
            assertNull(viewModel.dialog)
        }

    @Test
    fun `Delete from a row's menu takes that row alone and keeps the selection`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()
            viewModel.select(b)

            viewModel.act(SelectionAction.Delete, entry = a)

            assertEquals(listOf(JobRequest(JobKind.Trash, paths.take(1))), jobs.enqueued)
            assertEquals(1, viewModel.tab.selection.size)
        }

    @Test
    fun `Undo undoes the job the message was about, once`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()
            viewModel.act(SelectionAction.Delete, entry = a)
            val job = (viewModel.notice as DeleteNotice.Trashed).job

            viewModel.tell(DeleteIntent.Undo(job))

            assertEquals(JobKind.Undo, jobs.enqueued.last().kind)
            assertEquals(
                JobStatus.Cancelled,
                jobs
                    .observe()
                    .value
                    .first { it.id == job }
                    .status,
            )
            assertEquals(DeleteNotice.UndoQueued, viewModel.notice)

            viewModel.tell(DeleteIntent.Undo(job))
            assertEquals(refused(DeleteRefusal.TooLate), viewModel.notice)
            assertEquals(2, jobs.enqueued.size)
        }

    @Test
    fun `opening Trash takes the message with Undo away, and no other message`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()
            viewModel.act(SelectionAction.Delete, entry = a)

            viewModel.tell(DeleteIntent.OpenTrash)
            assertNull(viewModel.state.value.message)

            viewModel.onIntent(BrowserIntent.PathCopied)
            viewModel.tell(DeleteIntent.OpenTrash)
            assertEquals(
                BrowserMessage.Kind.PathCopied,
                viewModel.state.value.message
                    ?.kind,
            )
        }

    @Test
    fun `opening Trash while a delete is being queued takes its message away too, but not a refusal`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()
            val trash = holdTrashLookup(findsTrash = true)
            viewModel.act(SelectionAction.Delete, entry = a)
            viewModel.tell(DeleteIntent.OpenTrash)

            trash.release()

            assertEquals(listOf(JobKind.Trash), jobs.enqueued.map { it.kind })
            assertNull(viewModel.state.value.message)

            jobs.refuseNext = true
            viewModel.act(SelectionAction.Delete, entry = b)
            viewModel.tell(DeleteIntent.OpenTrash)
            assertEquals(refused(DeleteRefusal.InUse), viewModel.notice)
        }

    @Test
    fun `an Undo that meets another job, or cannot be saved, says so and can be tried again`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()
            viewModel.act(SelectionAction.Delete, entry = a)
            jobs.refuseNext = true

            viewModel.tell(DeleteIntent.Undo(JobId(1)))

            assertEquals(refused(DeleteRefusal.InUse, undo = JobId(1)), viewModel.notice)

            viewModel.act(SelectionAction.Delete, entry = b)
            val second = (viewModel.notice as DeleteNotice.Trashed).job
            jobs.failNext = SQLException("disk full")

            viewModel.tell(DeleteIntent.Undo(second))

            assertEquals(refused(DeleteRefusal.NotSaved, undo = second), viewModel.notice)
        }

    @Test
    fun `Delete forever asks first and queues nothing until the dialog's yes`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()
            viewModel.select(a, b)

            viewModel.act(SelectionAction.DeleteForever)

            assertEquals(listOf(a, b), viewModel.dialog?.what?.entries)
            assertNull(viewModel.dialog?.noTrash)
            assertTrue(jobs.enqueued.isEmpty())
            assertEquals(2, viewModel.tab.selection.size)

            viewModel.tell(DeleteIntent.Confirm)

            assertEquals(listOf(JobRequest(JobKind.Delete, paths)), jobs.enqueued)
            assertNull(viewModel.dialog)
            assertEquals(DeleteNotice.DeletedForever(2), viewModel.notice)
            assertTrue(viewModel.tab.selection.isEmpty())
        }

    @Test
    fun `Cancel deletes nothing and keeps the selection, and a late yes does nothing`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()
            viewModel.select(a)
            viewModel.act(SelectionAction.DeleteForever)

            viewModel.tell(DeleteIntent.Dismiss)
            assertNull(viewModel.dialog)
            viewModel.tell(DeleteIntent.Confirm)

            assertTrue(jobs.enqueued.isEmpty())
            assertEquals(1, viewModel.tab.selection.size)
        }

    @Test
    fun `the dialog's yes deletes what it showed, whatever is selected by then`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()
            viewModel.select(a)
            viewModel.act(SelectionAction.DeleteForever)
            viewModel.send(PaneIntent.SelectAll)

            viewModel.tell(DeleteIntent.Confirm)

            assertEquals(listOf(JobRequest(JobKind.Delete, paths.take(1))), jobs.enqueued)
        }

    @Test
    fun `Delete on a card without Trash asks, and deletes for good on yes`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()
            val card = viewModel.openCardWithoutTrash()

            viewModel.act(SelectionAction.Delete, entry = a)

            assertEquals(NoTrashReason.Storage, viewModel.dialog?.noTrash)
            assertTrue(jobs.enqueued.isEmpty())

            viewModel.tell(DeleteIntent.Confirm)
            assertEquals(listOf(JobRequest(JobKind.Delete, listOf(card.root().child("a.txt")))), jobs.enqueued)
        }

    @Test
    fun `the dialog closes when its card is pulled`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()
            val card = viewModel.openCardWithoutTrash()
            viewModel.act(SelectionAction.Delete, entry = a)

            volumes.unmount(card.id)

            assertNull(viewModel.dialog)
        }

    @Test
    fun `a delete that finds no Trash does not open over a name dialog opened meanwhile`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()
            val noTrash = holdTrashLookup(findsTrash = false)
            viewModel.act(SelectionAction.Delete, entry = a)
            viewModel.act(SelectionAction.Rename, entry = a)

            noTrash.release()

            assertNull(viewModel.dialog)
        }

    @Test
    fun `a delete that finds no Trash does not take the place of an open dialog`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()
            val noTrash = holdTrashLookup(findsTrash = false)
            viewModel.act(SelectionAction.Delete, entry = a)
            viewModel.act(SelectionAction.DeleteForever, entry = b)

            noTrash.release()
            assertEquals(listOf(b), viewModel.dialog?.what?.entries)

            viewModel.tell(DeleteIntent.Confirm)
            assertEquals(listOf(JobRequest(JobKind.Delete, paths.drop(1))), jobs.enqueued)
        }

    @Test
    fun `a yes and an Undo wait for the delete being queued, and a second Delete is dropped`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()
            viewModel.act(SelectionAction.Delete, entry = file("a.txt", size = 1_000))
            val first = (viewModel.notice as DeleteNotice.Trashed).job
            val trash = holdTrashLookup(findsTrash = true)
            viewModel.act(SelectionAction.Delete, entry = b)
            viewModel.act(SelectionAction.Delete, entry = b)

            viewModel.tell(DeleteIntent.Undo(first))
            viewModel.act(SelectionAction.DeleteForever, entry = a)
            viewModel.tell(DeleteIntent.Confirm)
            assertEquals(1, jobs.enqueued.size)
            trash.release()

            val kinds = listOf(JobKind.Trash, JobKind.Trash, JobKind.Undo, JobKind.Delete)
            assertEquals(kinds, jobs.enqueued.map { it.kind })
        }

    @Test
    fun `a refused delete says why and keeps the selection`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()
            viewModel.select(a)

            jobs.refuseNext = true
            viewModel.act(SelectionAction.Delete)
            assertEquals(refused(DeleteRefusal.InUse), viewModel.notice)

            jobs.failNext = SQLException("disk full")
            viewModel.act(SelectionAction.Delete)
            assertEquals(refused(DeleteRefusal.NotSaved), viewModel.notice)

            assertTrue(jobs.enqueued.isEmpty())
            assertEquals(1, viewModel.tab.selection.size)
        }

    @Test
    fun `a card that is read-only says so`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()
            val card = viewModel.openCardWithoutTrash()
            val sameCard = InMemoryProvider().apply { addFolder(card.root(), a) }
            volumes.mount(card.copy(access = Volume.Access.ReadOnly), sameCard)

            viewModel.act(SelectionAction.Delete, entry = a)

            assertEquals(refused(DeleteRefusal.Unwritable(FsError.ReadOnly)), viewModel.notice)
            assertNull(viewModel.dialog)
        }

    @Test
    fun `a folder Android keeps private is refused`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()
            viewModel.open("Android")

            viewModel.act(SelectionAction.Delete, entry = folder("data"))
            assertEquals(refused(DeleteRefusal.Private), viewModel.notice)
            viewModel.act(SelectionAction.DeleteForever, entry = folder("data"))
            assertNull(viewModel.dialog)
            assertTrue(jobs.enqueued.isEmpty())
        }

    @Test
    fun `a Delete tapped in a folder left since is dropped`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()
            viewModel.open("Music")

            viewModel.send(PaneIntent.Act(SelectionAction.Delete, from = home, entry = a))
            viewModel.send(PaneIntent.Act(SelectionAction.DeleteForever, from = home, entry = a))

            assertTrue(jobs.enqueued.isEmpty())
            assertNull(viewModel.dialog)
            assertNull(viewModel.notice)
        }
}
