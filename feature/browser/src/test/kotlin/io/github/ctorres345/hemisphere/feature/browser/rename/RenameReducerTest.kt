package io.github.ctorres345.hemisphere.feature.browser.rename

import android.database.SQLException
import io.github.ctorres345.hemisphere.core.domain.files.FolderLock
import io.github.ctorres345.hemisphere.core.fs.testing.FsCall
import io.github.ctorres345.hemisphere.core.fs.testing.file
import io.github.ctorres345.hemisphere.core.fs.testing.folder
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobRequest
import io.github.ctorres345.hemisphere.core.model.Listing
import io.github.ctorres345.hemisphere.core.model.ProviderRef
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.model.VolumeLimits
import io.github.ctorres345.hemisphere.core.model.root
import io.github.ctorres345.hemisphere.feature.browser.BrowserIntent
import io.github.ctorres345.hemisphere.feature.browser.BrowserMessage
import io.github.ctorres345.hemisphere.feature.browser.BrowserResult
import io.github.ctorres345.hemisphere.feature.browser.BrowserUiState
import io.github.ctorres345.hemisphere.feature.browser.BrowserViewModel
import io.github.ctorres345.hemisphere.feature.browser.BrowserViewModelFixture
import io.github.ctorres345.hemisphere.feature.browser.R
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneId
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneIntent
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneResult
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneState
import io.github.ctorres345.hemisphere.feature.browser.pane.TabState
import io.github.ctorres345.hemisphere.feature.browser.reduce
import io.github.ctorres345.hemisphere.feature.browser.selection.SelectionAction
import io.github.ctorres345.hemisphere.feature.browser.selection.keyOf
import kotlinx.coroutines.Job
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.time.Duration.Companion.milliseconds

/** The name checks as the user types, what confirm queues, and what the dialog says when it is refused. */
class RenameReducerTest : BrowserViewModelFixture() {
    private val card = Volume(VolumeId("sd"), "SD card", Volume.Kind.SdCard, limits = VolumeLimits.FAT32)
    private val phone = Volume(VolumeId("phone"), "Internal storage", Volume.Kind.Internal)

    private fun dialogOn(
        volume: Volume,
        entry: Entry?,
        vararg listed: Entry,
    ): BrowserUiState {
        val tab = TabState(listOf(volume.root()), listing = Listing(listed.toList(), complete = true))
        val state = BrowserUiState(panes = mapOf(PaneId.Left to PaneState(listOf(tab))), volumes = listOf(volume))
        return reduce(state, naming(NameResult.Opened(NameDialog(PaneId.Left, tab.folder, entry))))
    }

    private fun naming(result: NameResult) = BrowserResult.Naming(result)

    private fun BrowserUiState.problemOf(name: String) = reduce(this, naming(NameResult.Edited(name))).nameProblem()

    private fun BrowserViewModel.name(intent: NameIntent) = onIntent(BrowserIntent.Naming(intent))

    private fun BrowserViewModel.startRename(name: String) =
        send(PaneIntent.Act(SelectionAction.Rename, from = tab.folder, entry = row(name)))

    private fun BrowserViewModel.row(name: String) = tab.listing.entries.first { it.name == name }

    private fun BrowserViewModel.startNewFolder(name: String = "New folder") =
        send(PaneIntent.NewEntry(Entry.Kind.Folder, from = tab.folder, suggestion = name))

    private fun BrowserViewModel.startNewFile(name: String) =
        send(PaneIntent.NewEntry(Entry.Kind.File, from = tab.folder, suggestion = name))

    private val BrowserViewModel.dialog get() = state.value.naming

    @Test
    fun `an SD card refuses what its file system refuses`() {
        val state = dialogOn(card, file("a.txt"), file("a.txt"))

        assertEquals(NameProblem.Empty, state.problemOf(""))
        assertEquals(NameProblem.Empty, state.problemOf("  "))
        assertEquals(NameProblem.IllegalCharacter(':'), state.problemOf("Saves: old?"))
        assertEquals(NameProblem.IllegalCharacter('/'), state.problemOf("a/b"))
        assertEquals(NameProblem.NotAllowed, state.problemOf("a\tb"))
        assertEquals(NameProblem.BadEnding, state.problemOf("Saves."))
        assertEquals(NameProblem.BadEnding, state.problemOf("Saves "))
        assertEquals(NameProblem.TooLong, state.problemOf("x".repeat(256)))
        assertNull(state.problemOf("é".repeat(255)))
    }

    @Test
    fun `internal storage allows a colon and a dot at the end, and counts the length in bytes`() {
        val state = dialogOn(phone, file("a.txt"), file("a.txt"))

        assertNull(state.problemOf("Saves: old."))
        assertEquals(NameProblem.NotAllowed, state.problemOf(".."))
        assertEquals(NameProblem.IllegalCharacter('/'), state.problemOf("a/b"))
        assertNull(state.problemOf("x".repeat(255)))
        assertEquals(NameProblem.TooLong, state.problemOf("é".repeat(128)))
    }

    @Test
    fun `a name another row has is taken, compared as the volume does`() {
        val listed = arrayOf(file("a.txt"), file("b.txt"))

        assertEquals(NameProblem.Taken, dialogOn(card, listed[0], *listed).problemOf("B.TXT"))
        assertEquals(NameProblem.Taken, dialogOn(phone, listed[0], *listed).problemOf("b.txt"))
        assertNull(dialogOn(phone, listed[0], *listed).problemOf("B.txt"))
        assertEquals(NameProblem.Taken, dialogOn(card, entry = null, *listed).problemOf("A.txt"))
    }

    @Test
    fun `a case-only rename is not called taken`() {
        assertNull(dialogOn(card, file("a.txt"), file("a.txt"), file("b.txt")).problemOf("A.txt"))
    }

    @Test
    fun `a name that is taken while the dialog is open is found`() {
        val state = dialogOn(card, entry = null, folder("ROMs"))
        val typed = reduce(state, naming(NameResult.Edited("Saves")))
        assertNull(typed.nameProblem())

        val listing = Listing(listOf(folder("ROMs"), folder("Saves")), complete = true)
        val changed = PaneResult.ListingChanged(card.root(), listing)

        assertEquals(NameProblem.Taken, reduce(typed, BrowserResult.Pane(PaneId.Left, changed)).nameProblem())
    }

    @Test
    fun `a folder Android keeps private cannot be renamed, nor get a new folder`() {
        val data = folder("data")
        val tab =
            TabState(
                listOf(phone.root()),
                listing = Listing(listOf(data), complete = true),
                lock = FolderLock(lockedChildren = setOf("data")),
            )

        for ((locked, entry) in listOf(tab to data, tab.copy(lock = FolderLock(locked = true)) to null)) {
            val state = BrowserUiState(panes = mapOf(PaneId.Left to PaneState(listOf(locked))))
            val next = reduce(state, naming(NameResult.Opened(NameDialog(PaneId.Left, phone.root(), entry))))

            assertNull(next.naming)
            assertEquals(BrowserMessage.Kind.FolderIsPrivate, next.message?.kind)
        }
    }

    @Test
    fun `the dialog closes when its pane leaves the folder`() {
        val state = dialogOn(card, entry = null)

        val pulled = BrowserResult.Pane(PaneId.Left, PaneResult.VolumesChanged(setOf(phone.id), phone.root()))

        assertNull(reduce(state, pulled).naming)
    }

    @Test
    fun `each error has a message`() {
        val messages =
            mapOf(
                FsError.InvalidName to R.string.name_error_not_allowed,
                FsError.AlreadyExists to R.string.name_error_taken,
                FsError.AccessDenied to R.string.name_error_access_denied,
                FsError.ReadOnly to R.string.name_error_read_only,
                FsError.VolumeUnavailable to R.string.browser_error_volume_unavailable,
                FsError.NotFound to R.string.browser_error_not_found,
                FsError.Offline to R.string.browser_error_unreachable,
                FsError.Io("EIO") to R.string.name_error_generic,
            )

        assertEquals(messages, messages.mapValues { (error, _) -> error.asNameProblem().messageRes() })
    }

    @Test
    fun `rename queues a rename of that row and goes to its new name`() =
        runTest(main.dispatcher) {
            provider.addFolder(home, file("a.txt"), file("b.txt"))
            val viewModel = viewModel()
            viewModel.startRename("a.txt")
            assertEquals("a.txt", viewModel.dialog?.name)

            viewModel.name(NameIntent.Edit("c.txt"))
            viewModel.name(NameIntent.Confirm)

            assertEquals(
                listOf(JobRequest(JobKind.Rename, listOf(home.child("a.txt")), newName = "c.txt")),
                jobs.enqueued,
            )
            assertNull(viewModel.dialog)
            assertEquals("c.txt", viewModel.tab.reveal)

            viewModel.send(PaneIntent.Revealed("c.txt"))
            assertNull(viewModel.tab.reveal)
        }

    @Test
    fun `a renamed row leaves the selection, also where rows go by id`() =
        runTest(main.dispatcher) {
            val row = file("a.txt").copy(ref = ProviderRef("doc:1"))
            provider.addFolder(home, row, file("b.txt"))
            val viewModel = viewModel()
            viewModel.send(PaneIntent.LongPress(row, from = home))
            viewModel.send(PaneIntent.Act(SelectionAction.Rename, from = home))

            viewModel.name(NameIntent.Edit("c.txt"))
            viewModel.name(NameIntent.Confirm)

            assertEquals(emptySet<Any>(), viewModel.tab.selection)
        }

    @Test
    fun `renaming a row from its menu keeps the other rows selected`() =
        runTest(main.dispatcher) {
            provider.addFolder(home, file("a.txt"), file("b.txt"))
            val viewModel = viewModel()
            viewModel.send(PaneIntent.LongPress(viewModel.row("b.txt"), from = home))
            viewModel.startRename("a.txt")

            viewModel.name(NameIntent.Edit("c.txt"))
            viewModel.name(NameIntent.Confirm)

            assertEquals(setOf(viewModel.tab.keyOf(file("b.txt"))), viewModel.tab.selection)
        }

    @Test
    fun `confirming the old name closes the dialog and queues nothing`() =
        runTest(main.dispatcher) {
            provider.addFolder(home, file("a.txt"))
            val viewModel = viewModel()
            viewModel.startRename("a.txt")

            viewModel.name(NameIntent.Confirm)

            assertNull(viewModel.dialog)
            assertNull(viewModel.tab.reveal)
            assertEquals(emptyList<JobRequest>(), jobs.enqueued)
        }

    @Test
    fun `new folder queues the folder and goes to it`() =
        runTest(main.dispatcher) {
            provider.addFolder(home, file("a.txt"))
            val viewModel = viewModel()
            viewModel.startNewFolder()
            assertEquals("New folder", viewModel.dialog?.name)

            viewModel.name(NameIntent.Confirm)

            assertEquals(listOf(JobRequest(JobKind.CreateFolder, listOf(home.child("New folder")))), jobs.enqueued)
            assertNull(viewModel.dialog)
            assertEquals("New folder", viewModel.tab.reveal)
        }

    @Test
    fun `a row that comes long after the job was queued is not gone to`() =
        runTest(main.dispatcher) {
            provider.addFolder(home, file("a.txt"))
            val viewModel = viewModel()
            viewModel.startNewFolder()
            viewModel.name(NameIntent.Confirm)
            assertEquals("New folder", viewModel.tab.reveal)

            advanceTimeBy(REVEAL_WITHIN + 1.milliseconds)

            assertNull(viewModel.tab.reveal)
        }

    @Test
    fun `an earlier new folder does not stop a later one of the same name from being shown`() =
        runTest(main.dispatcher) {
            provider.addFolder(home, file("a.txt"))
            val viewModel = viewModel()
            viewModel.startNewFolder()
            viewModel.name(NameIntent.Confirm)
            viewModel.send(PaneIntent.Revealed("New folder"))
            advanceTimeBy(REVEAL_WITHIN - 1.milliseconds)
            viewModel.startNewFolder()
            viewModel.name(NameIntent.Confirm)

            advanceTimeBy(2.milliseconds)

            assertEquals("New folder", viewModel.tab.reveal)
        }

    @Test
    fun `a key pressed while the name is being queued does not change which row is shown`() {
        val submitted = reduce(dialogOn(phone, null), naming(NameResult.Submitted))

        val typed = reduce(submitted, naming(NameResult.Edited("Savesx")))
        val queued = reduce(typed, naming(NameResult.Queued("Saves")))

        assertEquals(
            "Saves",
            queued.panes
                .getValue(PaneId.Left)
                .tab.reveal,
        )
    }

    @Test
    fun `a name with a problem is not tried`() =
        runTest(main.dispatcher) {
            provider.addFolder(home, folder("New folder"))
            val viewModel = viewModel()
            viewModel.startNewFolder()

            viewModel.name(NameIntent.Confirm)

            assertNotNull(viewModel.dialog)
            assertEquals(false, viewModel.dialog?.submitting)
            assertEquals(emptyList<JobRequest>(), jobs.enqueued)
        }

    @Test
    fun `a refused name stays in the dialog with the reason, which goes away on the next edit`() =
        runTest(main.dispatcher) {
            provider.addFolder(home, file("a.txt"))
            val viewModel = viewModel()
            viewModel.startNewFolder(".Trash-hemisphere")

            viewModel.name(NameIntent.Confirm)
            assertEquals(NameProblem.NotAllowed, viewModel.dialog?.refusal)
            assertEquals(false, viewModel.dialog?.submitting)

            viewModel.name(NameIntent.Edit("Saves"))
            assertNull(viewModel.dialog?.refusal)
        }

    @Test
    fun `a name in use by a job can be tried again as it is`() =
        runTest(main.dispatcher) {
            provider.addFolder(home, file("a.txt"))
            val viewModel = viewModel()
            viewModel.startRename("a.txt")
            viewModel.name(NameIntent.Edit("c.txt"))
            jobs.refuseNext = true

            viewModel.name(NameIntent.Confirm)
            assertEquals(NameProblem.InUse, viewModel.dialog?.refusal)
            assertNull(viewModel.state.value.nameProblem())

            viewModel.name(NameIntent.Confirm)
            assertNull(viewModel.dialog)
            assertEquals(1, jobs.enqueued.size)
        }

    @Test
    fun `a rename that cannot be saved stays in the dialog and can be tried again`() =
        runTest(main.dispatcher) {
            provider.addFolder(home, file("a.txt"))
            val viewModel = viewModel()
            viewModel.startRename("a.txt")
            viewModel.name(NameIntent.Edit("c.txt"))
            jobs.failNext = SQLException("disk full")

            viewModel.name(NameIntent.Confirm)
            assertEquals("c.txt", viewModel.dialog?.name)
            assertEquals(NameProblem.NotSaved, viewModel.dialog?.refusal)
            assertEquals(false, viewModel.dialog?.submitting)

            viewModel.name(NameIntent.Confirm)
            assertNull(viewModel.dialog)
            assertEquals(1, jobs.enqueued.size)
        }

    @Test
    fun `a new folder that cannot be saved stays in the dialog and can be tried again`() =
        runTest(main.dispatcher) {
            provider.addFolder(home, file("a.txt"))
            val viewModel = viewModel()
            viewModel.startNewFolder("Saves")
            jobs.failNext = SQLException("disk full")

            viewModel.name(NameIntent.Confirm)
            assertEquals("Saves", viewModel.dialog?.name)
            assertEquals(NameProblem.NotSaved, viewModel.dialog?.refusal)
            assertEquals(false, viewModel.dialog?.submitting)

            viewModel.name(NameIntent.Confirm)
            assertNull(viewModel.dialog)
            assertEquals(1, jobs.enqueued.size)
        }

    @Test
    fun `a save that fails after its dialog closed shows nothing in the next one`() =
        runTest(main.dispatcher) {
            provider.addFolder(home, file("a.txt"))
            val viewModel = viewModel()
            viewModel.startNewFolder("Saves")
            val saving = Job()
            jobs.saving = saving
            jobs.failNext = SQLException("disk full")
            viewModel.name(NameIntent.Confirm)
            assertEquals(true, viewModel.dialog?.submitting)

            viewModel.name(NameIntent.Dismiss)
            viewModel.startNewFolder("Music")
            saving.complete()

            assertNull(jobs.failNext)
            assertEquals(NameDialog(PaneId.Left, home, entry = null, name = "Music"), viewModel.dialog)
        }

    @Test
    fun `a folder made by another app is found on confirm`() =
        runTest(main.dispatcher) {
            provider.capabilities = provider.capabilities.copy(watch = false)
            provider.addFolder(home, file("a.txt"))
            val viewModel = viewModel()
            viewModel.startNewFolder("Saves")
            provider.addFolder(home.child("Saves"))

            viewModel.name(NameIntent.Confirm)

            assertEquals(NameProblem.Taken, viewModel.dialog?.refusal)
        }

    @Test
    fun `a second confirm while the first is checked queues once, and a cancelled try queues nothing`() =
        runTest(main.dispatcher) {
            provider.addFolder(home, file("a.txt"))
            val viewModel = viewModel()
            viewModel.startNewFolder("Saves")
            val first = provider.stallNext(FsCall.Stat)
            viewModel.name(NameIntent.Confirm)
            viewModel.name(NameIntent.Confirm)
            first.awaitReached()
            first.release()
            assertEquals(1, jobs.enqueued.size)

            viewModel.startNewFolder("Games")
            val second = provider.stallNext(FsCall.Stat)
            viewModel.name(NameIntent.Confirm)
            second.awaitReached()
            viewModel.name(NameIntent.Dismiss)
            viewModel.startNewFolder("Music")
            second.release()

            assertEquals(1, jobs.enqueued.size)
            assertEquals(NameDialog(PaneId.Left, home, entry = null, name = "Music"), viewModel.dialog)
        }

    @Test
    fun `a rename or new folder tapped in a folder already left is dropped`() =
        runTest(main.dispatcher) {
            provider.addFolder(home, folder("Music"))
            provider.addFolder(music)
            val viewModel = viewModel()
            val row = viewModel.row("Music")
            viewModel.open("Music")

            viewModel.send(PaneIntent.Act(SelectionAction.Rename, from = home, entry = row))
            viewModel.send(PaneIntent.NewEntry(Entry.Kind.Folder, from = home, suggestion = "New folder"))

            assertNull(viewModel.dialog)
        }

    @Test
    fun `new file queues an empty file and goes to it`() =
        runTest(main.dispatcher) {
            provider.addFolder(home, file("a.txt"))
            val viewModel = viewModel()
            viewModel.startNewFile("notes.txt")

            viewModel.name(NameIntent.Confirm)

            assertEquals(listOf(JobRequest(JobKind.CreateFile, listOf(home.child("notes.txt")))), jobs.enqueued)
            assertEquals("notes.txt", viewModel.tab.reveal)
        }

    @Test
    fun `a new file with a name that is taken stays in the dialog, also when a hidden file has it`() =
        runTest(main.dispatcher) {
            provider.addFolder(home, file("a.txt"), file(".env"))
            val viewModel = viewModel()
            viewModel.startNewFile("a.txt")
            assertEquals(NameProblem.Taken, viewModel.state.value.nameProblem())

            viewModel.name(NameIntent.Edit(".env"))
            viewModel.name(NameIntent.Confirm)

            assertEquals(NameProblem.Taken, viewModel.dialog?.refusal)
            assertEquals(emptyList<JobRequest>(), jobs.enqueued)
        }

    @Test
    fun `a name that starts with a dot says the entry is hidden now, and nothing is gone to`() =
        runTest(main.dispatcher) {
            provider.addFolder(home, file("a.txt"))
            val viewModel = viewModel()
            for (open in listOf<() -> Unit>({ viewModel.startRename("a.txt") }, { viewModel.startNewFile("b") })) {
                val earlier = viewModel.state.value.message
                if (earlier != null) viewModel.onIntent(BrowserIntent.MessageShown(earlier.id))
                open()
                viewModel.name(NameIntent.Edit(".b"))
                viewModel.name(NameIntent.Confirm)

                assertNull(viewModel.dialog)
                assertNull(viewModel.tab.reveal)
                val message = viewModel.state.value.message
                assertEquals(BrowserMessage.Kind.NameIsHidden, message?.kind)
            }
        }

    @Test
    fun `while hidden files show, a name that starts with a dot is gone to like any other`() =
        runTest(main.dispatcher) {
            settings.setShowHiddenFiles(true)
            provider.addFolder(home, file("a.txt"))
            val viewModel = viewModel()
            viewModel.startRename("a.txt")
            viewModel.name(NameIntent.Edit(".b"))

            viewModel.name(NameIntent.Confirm)

            assertEquals(".b", viewModel.tab.reveal)
            assertNull(viewModel.state.value.message)
        }
}
