package io.github.ctorres345.hemisphere.core.jobs.rename

import io.github.ctorres345.hemisphere.core.jobs.RecordType
import io.github.ctorres345.hemisphere.core.jobs.copy
import io.github.ctorres345.hemisphere.core.jobs.id
import io.github.ctorres345.hemisphere.core.jobs.rename.RenameTestKit.Companion.DATA
import io.github.ctorres345.hemisphere.core.model.EnqueueResult
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.JobId
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobRequest
import io.github.ctorres345.hemisphere.core.model.JobStatus
import io.github.ctorres345.hemisphere.core.model.decodeFsPath
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Rename and new folder as short jobs (HEM-17): overlap refusals, running beside a long copy, Undo records. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RenameJobTest {
    private val kit = RenameTestKit()
    private val src = kit.root.child("src")
    private val dst = kit.root.child("dst")

    @After
    fun tearDown() = kit.close()

    @Test
    fun `a rename that overlaps a running copy is refused as in use`() =
        runBlocking<Unit> {
            val copyId = startHeldCopy()

            val overlapping = listOf(src, dst, src.child("a.rom"), kit.root)
            for (entry in overlapping) {
                assertEquals(EnqueueResult.InUse, kit.queue.enqueue(kit.rename(entry, "renamed")))
            }
            kit.jobs.runner.release(copyId)
        }

    @Test
    fun `renaming onto the name a copy creates is in use`() =
        runBlocking<Unit> {
            kit.memory.addFolder(dst.child("other"))
            val copyId = startHeldCopy()

            assertEquals(EnqueueResult.InUse, kit.queue.enqueue(kit.rename(dst.child("other"), "src")))
            kit.jobs.runner.release(copyId)
        }

    @Test
    fun `a running rename makes a copy of an overlapping path in use`() =
        runBlocking<Unit> {
            kit.memory.putFile(src.child("a.rom"), DATA)
            kit.memory.addFolder(dst)
            kit.jobs.saved(kit.rename(src, "games"), JobStatus.Paused)

            assertEquals(EnqueueResult.InUse, kit.queue.enqueue(copy(src.child("a.rom"), to = dst)))
        }

    @Test
    fun `a rename runs while a long copy to the same volume is running`() =
        runBlocking<Unit> {
            kit.memory.putFile(src.child("a.rom"), DATA)
            kit.memory.addFolder(dst)
            kit.memory.putFile(kit.root.child("notes.txt"), DATA)
            val copyId = kit.queue.enqueue(copy(src, to = dst)).id()
            kit.jobs.runner.awaitStart()

            val id = kit.queue.enqueue(kit.rename(kit.root.child("notes.txt"), "todo.txt")).id()

            assertEquals(JobStatus.Done, kit.awaitEnd(id))
            assertEquals(listOf("dst", "src", "todo.txt"), kit.names())
            assertEquals(
                JobStatus.Running,
                kit.queue
                    .observe()
                    .value
                    .first { it.id == copyId }
                    .status,
            )
            kit.jobs.runner.release(copyId)
        }

    @Test
    fun `a rename saves an Undo step with the new path and the old name`() =
        runBlocking<Unit> {
            kit.memory.putFile(kit.root.child("a.txt"), DATA)

            val id = kit.queue.enqueue(kit.rename(kit.root.child("a.txt"), "b.txt")).id()

            assertEquals(JobStatus.Done, kit.awaitEnd(id))
            val undo = kit.records(id).single()
            assertEquals(RecordType.UndoStep.name, undo.type)
            assertEquals(kit.root.child("b.txt"), (decodeFsPath(undo.path) as FsResult.Ok).value)
            assertEquals("a.txt", undo.detail)
        }

    @Test
    fun `a rename to an internal name fails in the runner too`() =
        runBlocking<Unit> {
            kit.memory.putFile(kit.root.child("a.txt"), DATA)

            val id = kit.queue.enqueue(kit.rename(kit.root.child("a.txt"), ".hemisphere-rename-9")).id()

            assertEquals(JobStatus.Failed, kit.awaitEnd(id))
            assertEquals(
                FsError.InvalidName.toString(),
                kit.queue
                    .observe()
                    .value
                    .first { it.id == id }
                    .error,
            )
            assertEquals(listOf("a.txt"), kit.names())
        }

    @Test
    fun `a new folder in a folder being copied into runs at once`() =
        runBlocking<Unit> {
            kit.memory.putFile(src.child("a.rom"), DATA)
            kit.memory.addFolder(dst)
            val copyId = kit.queue.enqueue(copy(src, to = dst)).id()
            kit.jobs.runner.awaitStart()

            val id = kit.queue.enqueue(newFolder(dst.child("Saves"))).id()

            assertEquals(JobStatus.Done, kit.awaitEnd(id))
            assertEquals(listOf("Saves"), kit.names(dst))
            val undo = kit.records(id).single()
            assertEquals(RecordType.UndoStep.name, undo.type)
            assertEquals(dst.child("Saves"), (decodeFsPath(undo.path) as FsResult.Ok).value)
            kit.jobs.runner.release(copyId)
        }

    @Test
    fun `a new folder onto the entry a copy creates is in use`() =
        runBlocking<Unit> {
            val copyId = startHeldCopy()

            assertEquals(EnqueueResult.InUse, kit.queue.enqueue(newFolder(dst.child("src"))))
            kit.jobs.runner.release(copyId)
        }

    @Test
    fun `a new folder onto a taken name fails`() =
        runBlocking<Unit> {
            kit.memory.addFolder(kit.root.child("Saves"))

            val id = kit.queue.enqueue(newFolder(kit.root.child("Saves"))).id()

            assertEquals(JobStatus.Failed, kit.awaitEnd(id))
            assertEquals(FsError.AlreadyExists.toString(), errorOf(id))
        }

    @Test
    fun `a new file is empty, and has an Undo step`() =
        runBlocking<Unit> {
            val file = kit.root.child("a.txt")

            val id = kit.queue.enqueue(JobRequest(JobKind.CreateFile, listOf(file))).id()

            assertEquals(JobStatus.Done, kit.awaitEnd(id))
            assertEquals(0, kit.memory.bytesOf(file)?.size)
            assertEquals(RecordType.UndoStep.name, kit.records(id).single().type)
        }

    @Test
    fun `a new file never replaces what is there`() =
        runBlocking<Unit> {
            val file = kit.root.child("a.txt")
            kit.memory.putFile(file, DATA)

            val id = kit.queue.enqueue(JobRequest(JobKind.CreateFile, listOf(file))).id()

            assertEquals(JobStatus.Failed, kit.awaitEnd(id))
            assertArrayEquals(DATA, kit.memory.bytesOf(file))
            assertEquals(FsError.AlreadyExists.toString(), errorOf(id))
        }

    private fun errorOf(id: JobId): String? =
        kit.queue
            .observe()
            .value
            .first { it.id == id }
            .error

    private fun newFolder(path: FsPath) = JobRequest(JobKind.CreateFolder, listOf(path))

    private suspend fun startHeldCopy(): JobId {
        kit.memory.putFile(src.child("a.rom"), DATA)
        kit.memory.addFolder(dst)
        val id = kit.queue.enqueue(copy(src, to = dst)).id()
        kit.jobs.runner.awaitStart()
        return id
    }
}
