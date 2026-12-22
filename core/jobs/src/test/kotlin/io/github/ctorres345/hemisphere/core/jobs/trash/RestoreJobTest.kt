package io.github.ctorres345.hemisphere.core.jobs.trash

import io.github.ctorres345.hemisphere.core.jobs.JobCursor
import io.github.ctorres345.hemisphere.core.jobs.answer
import io.github.ctorres345.hemisphere.core.jobs.awaitConflict
import io.github.ctorres345.hemisphere.core.jobs.awaitStatus
import io.github.ctorres345.hemisphere.core.jobs.db.toEntity
import io.github.ctorres345.hemisphere.core.jobs.id
import io.github.ctorres345.hemisphere.core.model.ConflictChoice
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.JobId
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobRequest
import io.github.ctorres345.hemisphere.core.model.JobStatus
import io.github.ctorres345.hemisphere.core.model.encode
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Restore puts Trash items back where they were, and never over something else (HEM-51). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RestoreJobTest {
    private val kit = TrashTestKit()

    @After
    fun tearDown() = kit.close()

    private val docs = kit.root.child("Docs")

    private fun restore(vararg ids: String) = JobRequest(JobKind.Restore, ids.map(kit.trash::idFolder))

    @Test
    fun `a file and a folder go back to where they were, with the parents that are gone`() =
        runBlocking<Unit> {
            val deep = docs.child("2026").child("a.txt")
            val games = kit.root.child("Games")
            kit.folder(docs)
            kit.folder(docs.child("2026"))
            kit.file(deep, "deep")
            kit.folder(games)
            kit.file(games.child("save.bin"), "save")
            assertEquals(JobStatus.Done, kit.run(JobRequest(JobKind.Trash, listOf(deep, games))))
            kit.memory.delete(docs)

            assertEquals(JobStatus.Done, kit.run(restore("aaaaaaaaaaa1", "aaaaaaaaaaa2")))

            assertEquals("deep", kit.text(deep))
            assertEquals("save", kit.text(games.child("save.bin")))
            kit.assertInTrash()
            assertEquals(
                emptyList<Any>(),
                kit.jobs.database
                    .trash()
                    .onVolume(kit.root.volume.value),
            )
            assertEquals(emptyList<Any>(), kit.lastJobRecords())
        }

    @Test
    fun `a taken name is a conflict, and Skip leaves both`() =
        runBlocking<Unit> {
            kit.trashed("restoreme001", "a.txt", text = "old")
            kit.file(kit.root.child("a.txt"), "new")

            val id = kit.queue.enqueue(restore("restoreme001")).id()
            val asked = kit.queue.answer(id, ConflictChoice.Skip)

            assertEquals(JobStatus.Done, kit.awaitEnd(id))
            assertTrue(asked.canReplace)
            assertFalse(asked.permanent)
            assertEquals("new", kit.text(kit.root.child("a.txt")))
            kit.assertInTrash("restoreme001")
            assertEquals(listOf("Skip"), kit.lastJobRecords().map { it.type })
        }

    @Test
    fun `Keep both restores under the next free name`() =
        runBlocking<Unit> {
            kit.trashed("restoreme001", "a.txt", text = "old")
            kit.file(kit.root.child("a.txt"), "new")

            val id = kit.queue.enqueue(restore("restoreme001")).id()
            kit.queue.answer(id, ConflictChoice.KeepBoth)

            assertEquals(JobStatus.Done, kit.awaitEnd(id))
            assertEquals("new", kit.text(kit.root.child("a.txt")))
            assertEquals("old", kit.text(kit.root.child("a (2).txt")))
            kit.assertInTrash()
        }

    @Test
    fun `Replace sends the file that has the name to Trash first`() =
        runBlocking<Unit> {
            kit.trashed("restoreme001", "a.txt", text = "old")
            kit.file(kit.root.child("a.txt"), "new")

            val id = kit.queue.enqueue(restore("restoreme001")).id()
            kit.queue.answer(id, ConflictChoice.Replace)

            assertEquals(JobStatus.Done, kit.awaitEnd(id))
            assertEquals("old", kit.text(kit.root.child("a.txt")))
            val replaced = kit.lastJobRecords().single()
            assertEquals("Replace", replaced.type)
            assertEquals("new", kit.text(kit.trash.idFolder(checkNotNull(replaced.detail)).child("a.txt")))
            assertEquals(listOf(replaced.detail), kit.names(kit.trash.files))
        }

    @Test
    fun `a folder whose name a folder has is a conflict, never merged`() =
        runBlocking<Unit> {
            kit.support.hasTrash(kit.root.volume)
            kit.file(kit.trash.infoFile("restoreme001"), TrashInfo(listOf("Docs"), TrashTestKit.NOW).text())
            kit.folder(kit.trash.idFolder("restoreme001"))
            kit.folder(kit.trash.idFolder("restoreme001").child("Docs"))
            kit.file(
                kit.trash
                    .idFolder("restoreme001")
                    .child("Docs")
                    .child("old.txt"),
            )
            kit.folder(docs)

            val id = kit.queue.enqueue(restore("restoreme001")).id()
            val asked = kit.queue.answer(id, ConflictChoice.KeepBoth)

            assertEquals(JobStatus.Done, kit.awaitEnd(id))
            assertFalse(asked.canReplace)
            assertEquals(Entry.Kind.Folder, asked.existing?.kind)
            assertEquals(emptyList<String>(), kit.names(docs))
            assertEquals(listOf("old.txt"), kit.names(kit.root.child("Docs (2)")))
        }

    @Test
    fun `a file where a parent folder was fails the item and keeps it in Trash`() =
        runBlocking<Unit> {
            kit.trashed("restoreme001", "Docs", "a.txt")
            kit.trashed("restoreme002", "b.txt")
            kit.file(docs, "not a folder")

            assertEquals(JobStatus.Done, kit.run(restore("restoreme001", "restoreme002")))

            assertEquals("not a folder", kit.text(docs))
            assertTrue(kit.exists(kit.root.child("b.txt")))
            kit.assertInTrash("restoreme001")
            assertEquals(listOf("Failure"), kit.lastJobRecords().map { it.type })
        }

    @Test
    fun `a failed move keeps the item in Trash, and one that reports an error but landed is done`() =
        runBlocking<Unit> {
            kit.trashed("restoreme001", "a.txt")
            kit.provider.failMoves = true
            assertEquals(JobStatus.Failed, kit.run(restore("restoreme001")))
            kit.assertInTrash("restoreme001")

            kit.provider.failMoves = false
            kit.provider.failAfterMove = true
            assertEquals(JobStatus.Done, kit.run(restore("restoreme001")))
            assertTrue(kit.exists(kit.root.child("a.txt")))
            kit.assertInTrash()
        }

    @Test
    fun `an item a failed move left renamed in Trash is not taken for restored`() =
        runBlocking<Unit> {
            kit.trashed("restoreme001", "a.txt", text = "old")
            kit.file(kit.root.child("a.txt"), "new")
            kit.provider.failAfterRename = true
            val id = kit.queue.enqueue(restore("restoreme001")).id()
            kit.provider.onRename = { kit.file(kit.root.child("a (2).txt"), "raced") }

            kit.queue.answer(id, ConflictChoice.KeepBoth)

            assertEquals(JobStatus.Failed, kit.awaitEnd(id))
            assertEquals("raced", kit.text(kit.root.child("a (2).txt")))
            kit.assertInTrash("restoreme001")
        }

    @Test
    fun `a root that is no Trash item is refused`() =
        runBlocking<Unit> {
            kit.file(kit.root.child("a.txt"))
            kit.trashed("restoreme001", "b.txt")
            val roots = listOf(kit.root.child("a.txt"), kit.trash.files, kit.trash.infoFile("restoreme001"))

            assertEquals(JobStatus.Failed, kit.run(JobRequest(JobKind.Restore, roots)))

            assertEquals(3, kit.lastJobRecords().size)
            kit.assertInTrash("restoreme001")
        }

    private suspend fun restoreKilledAfterSaving(target: FsPath): JobId =
        JobId(
            kit.jobs.database.jobs().insert(
                restore("restoreme001").toEntity().copy(
                    status = JobStatus.Paused.name,
                    cursorLastItem = "0",
                    cursorTarget = target.encode(),
                    cursorRenameDue = true,
                ),
            ),
        )

    @Test
    fun `a run that died right after the move is done on resume, without a question`() =
        runBlocking<Unit> {
            kit.trashed("restoreme001", "a.txt", text = "old")
            kit.provider.move(kit.trash.idFolder("restoreme001").child("a.txt"), kit.root.child("a.txt"))
            val id = restoreKilledAfterSaving(kit.root.child("a.txt"))

            kit.queue.resume(id)

            assertEquals(JobStatus.Done, kit.awaitEnd(id))
            assertEquals("old", kit.text(kit.root.child("a.txt")))
            kit.assertInTrash()
            assertEquals(emptyList<Any>(), kit.lastJobRecords())
        }

    @Test
    fun `a run that died right before the move asks when another file took the name since`() =
        runBlocking<Unit> {
            kit.trashed("restoreme001", "a.txt", text = "old")
            kit.file(kit.root.child("a.txt"), "someone else's")
            val id = restoreKilledAfterSaving(kit.root.child("a.txt"))

            kit.queue.resume(id)
            kit.queue.awaitConflict(id)
            assertNull("a kill now must not take the other file for this one", kit.jobs.row(id).cursorTarget)
            kit.queue.pause(id)
            kit.queue.awaitStatus(id, JobStatus.Paused)
            kit.queue.resume(id)
            kit.queue.answer(id, ConflictChoice.Skip)

            assertEquals(JobStatus.Done, kit.awaitEnd(id))
            assertEquals("someone else's", kit.text(kit.root.child("a.txt")))
            kit.assertInTrash("restoreme001")
        }

    @Test
    fun `a run that died after SAF renamed the item for Keep both can still restore it`() =
        runBlocking<Unit> {
            kit.trashed("restoreme001", "a.txt", text = "old")
            kit.file(kit.root.child("a.txt"), "new")
            val held = kit.trash.idFolder("restoreme001").child("a.txt")
            kit.provider.move(held, held.parent().child("a (2).txt"))
            val id = restoreKilledAfterSaving(kit.root.child("a (2).txt"))

            kit.queue.resume(id)
            kit.queue.answer(id, ConflictChoice.KeepBoth)

            assertEquals(JobStatus.Done, kit.awaitEnd(id))
            assertEquals("new", kit.text(kit.root.child("a.txt")))
            assertEquals("old", kit.text(kit.root.child("a (2).txt")))
            kit.assertInTrash()
        }

    @Test
    fun `nothing is restored through a parent folder that is a link`() =
        runBlocking<Unit> {
            kit.trashed("restoreme001", "Docs", "sub", "a.txt")
            kit.folder(docs)
            kit.provider.links += docs

            assertEquals(JobStatus.Failed, kit.run(restore("restoreme001")))

            kit.assertInTrash("restoreme001")
            assertEquals(emptyList<String>(), kit.names(docs))
        }

    @Test
    fun `an item stays listed while its folder holds more than what was restored`() =
        runBlocking<Unit> {
            kit.trashed("restoreme001", "a.txt")
            kit.file(kit.trash.idFolder("restoreme001").child("extra.txt"))
            kit.scan.onMount(kit.root.volume)

            assertEquals(JobStatus.Done, kit.run(restore("restoreme001")))

            assertTrue(kit.exists(kit.root.child("a.txt")))
            kit.assertInTrash("restoreme001")
            val rows =
                kit.jobs.database
                    .trash()
                    .onVolume(kit.root.volume.value)
            assertEquals(listOf("restoreme001"), rows.map { it.trashName })
        }

    @Test
    fun `an id folder that is a link is never restored from`() =
        runBlocking<Unit> {
            kit.trashed("restoreme001", "a.txt")
            kit.provider.links += kit.trash.idFolder("restoreme001")

            assertEquals(JobStatus.Failed, kit.run(restore("restoreme001")))

            kit.assertInTrash("restoreme001")
            assertFalse(kit.exists(kit.root.child("a.txt")))
        }

    @Test
    fun `cancelling after a move that was not saved forgets the item`() =
        runBlocking<Unit> {
            kit.trashed("restoreme001", "a.txt")
            kit.provider.move(kit.trash.idFolder("restoreme001").child("a.txt"), kit.root.child("a.txt"))
            val place = JobCursor(lastItem = "0", target = kit.root.child("a.txt"), renameDue = true)

            assertEquals(emptyList<Any>(), kit.restoreRunner.cancelled(restore("restoreme001"), place))

            assertTrue(kit.exists(kit.root.child("a.txt")))
            kit.assertInTrash()
        }

    @Test
    fun `cancelling a restore that waits for an answer leaves both files`() =
        runBlocking<Unit> {
            kit.trashed("restoreme001", "a.txt", text = "old")
            kit.file(kit.root.child("a.txt"), "new")
            val id = kit.queue.enqueue(restore("restoreme001")).id()
            kit.queue.awaitConflict(id)

            kit.queue.cancel(id)

            assertEquals(JobStatus.Cancelled, kit.awaitEnd(id))
            assertEquals("new", kit.text(kit.root.child("a.txt")))
            kit.assertInTrash("restoreme001")
        }
}
