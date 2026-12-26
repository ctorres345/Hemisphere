package io.github.ctorres345.hemisphere.core.jobs.undo

import io.github.ctorres345.hemisphere.core.jobs.copy.ReadGate
import io.github.ctorres345.hemisphere.core.jobs.undo.UndoTestKit.Companion.copy
import io.github.ctorres345.hemisphere.core.jobs.undo.UndoTestKit.Companion.move
import io.github.ctorres345.hemisphere.core.jobs.undo.UndoTestKit.Companion.newFile
import io.github.ctorres345.hemisphere.core.jobs.undo.UndoTestKit.Companion.newFolder
import io.github.ctorres345.hemisphere.core.jobs.undo.UndoTestKit.Companion.rename
import io.github.ctorres345.hemisphere.core.jobs.undo.UndoTestKit.Companion.trash
import io.github.ctorres345.hemisphere.core.model.ConflictChoice
import io.github.ctorres345.hemisphere.core.model.EnqueueResult
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.JobId
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobRequest
import io.github.ctorres345.hemisphere.core.model.JobStatus
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Undo of a finished or running job (HEM-52): each kind gives the earlier tree back, and nothing is overwritten. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UndoTest {
    private var kit = UndoTestKit()
    private val roms get() = kit.sd.child("ROMs")
    private val games get() = kit.internal.child("Games")

    @After
    fun tearDown() = kit.close()

    private fun seed() {
        kit.file(roms.child("a.bin"), "first file")
        kit.file(roms.child("sub").child("b.bin"), "second file, longer")
        kit.file(kit.sd.child("c.bin"), "third")
        kit.file(games.child("other.bin"), "stays")
    }

    private suspend fun assertUndoRestores(
        request: JobRequest,
        answer: ConflictChoice? = null,
    ) {
        val before = kit.tree()
        val job = kit.run(request, answer)
        assertNotEquals("the job changed nothing", before, kit.tree())

        val undone = kit.undo(job)

        assertEquals(undone.toString(), JobStatus.Done, undone.status)
        assertEquals(before, kit.tree())
    }

    @Test
    fun `undo of a delete brings every entry back from Trash`() =
        runBlocking {
            seed()
            assertUndoRestores(trash(roms, kit.sd.child("c.bin")))
            assertEquals(0, kit.trashed())
        }

    @Test
    fun `undo of a delete makes a missing parent folder again`() =
        runBlocking<Unit> {
            seed()
            val before = kit.tree()
            val job = kit.run(trash(roms.child("sub").child("b.bin")))
            kit.memory.delete(roms.child("sub"))

            assertEquals(JobStatus.Done, kit.undo(job).status)

            assertEquals(before, kit.tree())
        }

    @Test
    fun `undo of a move on one volume moves the entries back`() =
        runBlocking {
            seed()
            kit.memory.addFolder(kit.sd.child("dst"))
            assertUndoRestores(move(kit.sd.child("dst"), roms, kit.sd.child("c.bin")))
        }

    @Test
    fun `undo of a move to another volume copies the files back and removes the folders it made`() =
        runBlocking {
            seed()
            assertUndoRestores(move(games, roms, kit.sd.child("c.bin")))
            assertEquals(UndoTestKit.OLD, kit.modified(roms.child("a.bin")))
        }

    @Test
    fun `undo of a merge keeps the folder that was there before, with its files`() =
        runBlocking {
            seed()
            kit.file(games.child("ROMs").child("mine.bin"), "was here")
            assertUndoRestores(move(games, roms))
        }

    @Test
    fun `undo of a merge on one volume takes only the moved entries out again`() =
        runBlocking {
            seed()
            kit.file(
                kit.sd
                    .child("dst")
                    .child("ROMs")
                    .child("mine.bin"),
                "was here",
            )
            assertUndoRestores(move(kit.sd.child("dst"), roms))
        }

    @Test
    fun `undo of an empty folder merged into another makes it again`() =
        runBlocking {
            kit.memory.addFolder(roms)
            kit.memory.addFolder(games.child("ROMs"))
            assertUndoRestores(move(games, roms))
        }

    @Test
    fun `undo of a move with Keep both gives the old names back`() =
        runBlocking {
            seed()
            kit.file(games.child("c.bin"), "taken")
            assertUndoRestores(move(games, kit.sd.child("c.bin")), ConflictChoice.KeepBoth)
        }

    @Test
    fun `undo of a rename gives the old name back`() =
        runBlocking {
            seed()
            assertUndoRestores(rename(roms, "Roms 2"))
        }

    @Test
    fun `undo of a case-only rename gives the old case back`() =
        runBlocking {
            kit = UndoTestKit(caseInsensitive = true)
            seed()
            assertUndoRestores(rename(roms.child("a.bin"), "A.BIN"))
        }

    @Test
    fun `undo of a new folder removes it`() =
        runBlocking {
            seed()
            assertUndoRestores(newFolder(games.child("Saves")))
        }

    @Test
    fun `undo works on a volume that finds entries by id`() =
        runBlocking {
            kit = UndoTestKit(idAddressed = true)
            seed()
            assertUndoRestores(trash(roms))
            assertUndoRestores(move(games, roms))
            assertUndoRestores(rename(roms, "Roms 2"))
        }

    @Test
    fun `undo of a copy with Replace puts the replaced file back and the copy in Trash`() =
        runBlocking {
            seed()
            kit.file(games.child("c.bin"), "the old one")
            assertUndoRestores(copy(games, kit.sd.child("c.bin")), ConflictChoice.Replace)
            // The copy is not deleted for good: it took the replaced file's place in Trash.
            assertEquals(1, kit.trashed())
        }

    @Test
    fun `undo of an extraction with Replace puts the replaced file back`() =
        runBlocking {
            seed()
            kit.memory.putFile(games.child("new.zip"), zipOf("c.bin", "from the zip"))
            kit.file(games.child("new").child("c.bin"), "the old one")
            val extract = JobRequest(JobKind.Extract, listOf(games.child("new.zip")), games, newName = "new")
            assertUndoRestores(extract, ConflictChoice.Replace)
            assertEquals(1, kit.trashed())
        }

    @Test
    fun `undo of a move with Replace moves the new file back and restores the old one`() =
        runBlocking {
            seed()
            kit.file(games.child("c.bin"), "the old one")
            assertUndoRestores(move(games, kit.sd.child("c.bin")), ConflictChoice.Replace)
            assertEquals(0, kit.trashed())
        }

    @Test
    fun `undo of two files that went to one name, the second replacing the first, gives all three back`() =
        runBlocking {
            seed()
            kit.file(games.child("c.bin"), "the old one")
            kit.file(roms.child("c.bin"), "another third")
            val both = arrayOf(kit.sd.child("c.bin"), roms.child("c.bin"))
            assertUndoRestores(move(games, *both), ConflictChoice.Replace)
            assertUndoRestores(copy(games, *both), ConflictChoice.Replace)
        }

    @Test
    fun `undo of a move stops when a file took the name of a folder it removed`() =
        runBlocking<Unit> {
            seed()
            val job = kit.run(move(games, kit.sd.child("c.bin"), roms))
            kit.file(roms, "someone else's")
            assertUndoStops(job, UndoProblem.TAKEN)
        }

    @Test
    fun `a copy that replaced nothing cannot be undone`() =
        runBlocking<Unit> {
            seed()
            val job = kit.run(copy(games, roms))
            assertNull(kit.queue.undoable())
            assertNull(kit.queue.undo(job))
        }

    @Test
    fun `undo of a running move cancels it and moves back only the finished files`() =
        runBlocking<Unit> {
            seed()
            kit.file(kit.sd.child("d.bin"), "a file still being moved")
            val before = kit.tree()
            val gate = ReadGate(after = 4)
            // The second file's read stops half way, with the first one moved.
            kit.provider.beforeStat = { if (it == games.child("c.bin")) kit.provider.gate = gate }
            val job = kit.enqueue(move(games, kit.sd.child("c.bin"), kit.sd.child("d.bin")))
            gate.reached.await()
            assertNull(kit.tree()[kit.sd.child("c.bin").toString()])

            val undo = async { kit.undo(job) }
            delay(STOP_ASKED_MS)
            gate.release()

            assertEquals(JobStatus.Done, undo.await().status)
            assertEquals(JobStatus.Cancelled, kit.awaitEnd(job).status)
            assertEquals(before, kit.tree())
        }

    @Test
    fun `undo of a new folder that has a file in it keeps the folder and says so`() =
        runBlocking<Unit> {
            seed()
            val folder = games.child("Saves")
            val job = kit.run(newFolder(folder))
            kit.file(folder.child("save.sav"), "mine")
            val filled = kit.tree()

            val undone = kit.undo(job)

            assertEquals(JobStatus.Failed to UndoProblem.NOT_EMPTY, undone.status to undone.error)
            assertEquals(filled, kit.tree())
        }

    @Test
    fun `undo after a file was edited stops and leaves everything as it is`() =
        runBlocking<Unit> {
            for (to in listOf(games, kit.sd.child("dst"))) {
                seed()
                kit.memory.addFolder(kit.sd.child("dst"))
                val job = kit.run(move(to, kit.sd.child("c.bin"), roms.child("a.bin")))
                kit.file(to.child("a.bin"), "edited", UndoTestKit.NOW)
                assertUndoStops(job, UndoProblem.CHANGED)
            }
        }

    @Test
    fun `undo of a rename after the file was edited stops`() =
        runBlocking<Unit> {
            seed()
            val job = kit.run(rename(kit.sd.child("c.bin"), "d.bin"))
            kit.file(kit.sd.child("d.bin"), "edited", UndoTestKit.NOW)
            assertUndoStops(job, UndoProblem.CHANGED)
        }

    @Test
    fun `undo after an entry was moved again stops, also when it can be found by id`() =
        runBlocking<Unit> {
            kit = UndoTestKit(idAddressed = true)
            seed()
            val job = kit.run(move(games, kit.sd.child("c.bin"), roms.child("a.bin")))
            kit.memory.move(games.child("a.bin"), kit.internal.child("a.bin"))
            assertUndoStops(job, UndoProblem.CHANGED)
        }

    @Test
    fun `undo never overwrites what took the old name`() =
        runBlocking<Unit> {
            val file = kit.sd.child("c.bin")
            for (request in listOf(trash(file), rename(file, "d.bin"), move(games, file))) {
                seed()
                val job = kit.run(request)
                kit.file(file, "someone else's")
                assertUndoStops(job, UndoProblem.TAKEN)
                kit.memory.delete(games.child("c.bin"))
            }
        }

    @Test
    fun `undo of a delete after its files were restored from Trash changes nothing`() =
        runBlocking<Unit> {
            seed()
            val before = kit.tree()
            val job = kit.run(trash(roms, kit.sd.child("c.bin")))
            kit.restoreAll()

            assertEquals(JobStatus.Failed, kit.undo(job).status)

            assertEquals(before, kit.tree())
        }

    @Test
    fun `undo of a copy with Replace stops when the new file was edited`() =
        runBlocking<Unit> {
            seed()
            kit.file(games.child("c.bin"), "the old one")
            val job = kit.run(copy(games, kit.sd.child("c.bin")), ConflictChoice.Replace)
            kit.file(games.child("c.bin"), "edited", UndoTestKit.NOW)
            assertUndoStops(job, UndoProblem.CHANGED)
        }

    @Test
    fun `a double tap undoes once`() =
        runBlocking<Unit> {
            seed()
            val before = kit.tree()
            val job = kit.run(trash(roms))

            val taps = List(2) { async { kit.queue.undo(job) } }.awaitAll()

            val reverse = taps.filterNotNull().single() as EnqueueResult.Accepted
            assertEquals(JobStatus.Done, kit.awaitEnd(reverse.id).status)
            assertEquals(before, kit.tree())
        }

    @Test
    fun `only the last undoable job can be undone, also after its row was cleared`() =
        runBlocking<Unit> {
            seed()
            val first = kit.run(trash(kit.sd.child("c.bin")))
            val before = kit.tree()
            val second = kit.run(trash(roms))
            kit.run(copy(games, games.child("other.bin")))
            kit.queue.clearFinished()

            assertNull(kit.queue.undo(first))
            assertEquals(second, kit.queue.undoable()?.id)
            assertEquals(JobStatus.Done, kit.undo(second).status)

            assertEquals(before[roms.child("a.bin").toString()], kit.tree()[roms.child("a.bin").toString()])
            assertNull(kit.queue.undoable())
        }

    @Test
    fun `an undo refused because a job uses its paths can be tried again`() =
        runBlocking<Unit> {
            seed()
            val job = kit.run(rename(roms, "Roms 2"))
            val gate = ReadGate(after = 4)
            kit.provider.gate = gate
            val copying = kit.enqueue(copy(games, kit.sd.child("Roms 2")))
            gate.reached.await()

            assertEquals(EnqueueResult.InUse, kit.queue.undo(job))

            gate.release()
            kit.awaitEnd(copying)
            assertEquals(JobStatus.Done, kit.undo(job).status)
        }

    private suspend fun assertUndoStops(
        job: JobId,
        reason: String,
    ) {
        val before = kit.tree()
        val undone = kit.undo(job)
        assertEquals(JobStatus.Failed to reason, undone.status to undone.error)
        assertEquals(before, kit.tree())
    }

    private suspend fun UndoTestKit.modified(path: FsPath) = (memory.stat(path) as FsResult.Ok).value.modified

    private fun zipOf(
        name: String,
        text: String,
    ): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            zip.putNextEntry(ZipEntry(name))
            zip.write(text.toByteArray())
        }
        return out.toByteArray()
    }

    private companion object {
        /** Enough for the undo to ask for the cancel while the read is held. */
        const val STOP_ASKED_MS = 300L
    }

    @Test
    fun `undo of a new file removes it, also where entries are found by id`() =
        runBlocking {
            for (byId in listOf(false, true)) {
                kit = UndoTestKit(idAddressed = byId)
                seed()
                assertUndoRestores(newFile(games.child("notes.txt")))
            }
        }

    @Test
    fun `undo of a new file that was written to keeps the file and says so`() =
        runBlocking<Unit> {
            seed()
            val file = games.child("notes.txt")
            val job = kit.run(newFile(file))
            kit.file(file, "mine")
            val written = kit.tree()

            val undone = kit.undo(job)

            assertEquals(JobStatus.Failed to UndoProblem.FILE_NOT_EMPTY, undone.status to undone.error)
            assertEquals(written, kit.tree())
        }

    @Test
    fun `undo of a new file that is gone, or a folder now, changes nothing and says so`() =
        runBlocking<Unit> {
            for (isFolder in listOf(false, true)) {
                seed()
                val file = games.child("notes.txt")
                val job = kit.run(newFile(file))
                kit.memory.delete(file)
                if (isFolder) kit.memory.addFolder(file)
                val before = kit.tree()

                val undone = kit.undo(job)

                assertEquals(JobStatus.Failed to UndoProblem.CHANGED, undone.status to undone.error)
                assertEquals(before, kit.tree())
            }
        }

    @Test
    fun `a folder is copied, moved and sent to Trash with its hidden files`() =
        runBlocking<Unit> {
            kit.file(roms.child(".cover").child("a.png"), "picture")
            kit.file(roms.child(".nomedia"), "")
            kit.memory.addFolder(games)
            val hidden = listOf(".cover", ".cover/a.png", ".nomedia")

            kit.run(copy(games, roms))
            assertEquals(hidden, kit.inside(games.child("ROMs")))
            kit.run(move(kit.internal, roms))
            assertEquals(hidden, kit.inside(kit.internal.child("ROMs")))
            assertEquals(emptyList<String>(), kit.inside(roms))

            val trashed = kit.run(trash(kit.internal.child("ROMs")))
            assertEquals(emptyList<String>(), kit.inside(kit.internal.child("ROMs")))
            kit.undo(trashed)
            assertEquals(hidden, kit.inside(kit.internal.child("ROMs")))
        }

    /** What [folder] holds at any depth, by path from it. */
    private suspend fun UndoTestKit.inside(folder: FsPath): List<String> {
        val start = "$folder".dropLast(1) + "/"
        return tree().keys.filter { it.startsWith(start) }.map { it.removePrefix(start).dropLast(1) }
    }
}
