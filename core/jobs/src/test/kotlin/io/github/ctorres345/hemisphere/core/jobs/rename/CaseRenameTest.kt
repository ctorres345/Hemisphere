package io.github.ctorres345.hemisphere.core.jobs.rename

import io.github.ctorres345.hemisphere.core.jobs.answer
import io.github.ctorres345.hemisphere.core.jobs.describe
import io.github.ctorres345.hemisphere.core.jobs.id
import io.github.ctorres345.hemisphere.core.jobs.rename.RenameTestKit.Companion.DATA
import io.github.ctorres345.hemisphere.core.model.ConflictChoice
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.JobStatus
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A case-only rename goes through `.hemisphere-rename-<job>` on a case-insensitive volume (HEM-17). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CaseRenameTest {
    private var kit = RenameTestKit(caseInsensitive = true)

    @After
    fun tearDown() = kit.close()

    @Test
    fun `a dot txt to A dot txt works on a case-insensitive volume that ignores case-only renames`() =
        runBlocking<Unit> {
            kit.memory.putFile(kit.root.child("a.txt"), DATA)

            val id = kit.queue.enqueue(kit.rename(kit.root.child("a.txt"), "A.txt")).id()

            assertEquals(JobStatus.Done, kit.awaitEnd(id))
            assertEquals(listOf("A.txt"), kit.names())
            assertArrayEquals(DATA, kit.memory.bytesOf(kit.root.child("A.txt")))
            assertEquals(2, kit.provider.renames)
            assertEquals(null, kit.jobs.row(id).tempPath)
            assertEquals("a.txt", kit.records(id).single().detail)
        }

    @Test
    fun `a rename that only changes case works on a case-sensitive volume too`() =
        runBlocking<Unit> {
            kit.close()
            kit = RenameTestKit(caseInsensitive = false)
            kit.memory.putFile(kit.root.child("a.txt"), DATA)

            val id = kit.queue.enqueue(kit.rename(kit.root.child("a.txt"), "A.txt")).id()

            assertEquals(JobStatus.Done, kit.awaitEnd(id))
            assertEquals(listOf("A.txt"), kit.names())
        }

    @Test
    fun `a case-only rename works on a volume that folds case without saying so`() =
        runBlocking<Unit> {
            kit.close()
            kit = RenameTestKit(foldsUnannounced = true)
            kit.memory.putFile(kit.root.child("a.txt"), DATA)
            kit.memory.putFile(kit.root.child("roms").child("b.txt"), DATA)

            val file = kit.queue.enqueue(kit.rename(kit.root.child("a.txt"), "A.txt")).id()
            assertEquals(JobStatus.Done, kit.awaitEnd(file))
            val folder = kit.queue.enqueue(kit.rename(kit.root.child("roms"), "ROMs")).id()
            assertEquals(JobStatus.Done, kit.awaitEnd(folder))

            assertEquals(listOf("A.txt", "ROMs"), kit.names())
            assertArrayEquals(DATA, kit.memory.bytesOf(kit.root.child("ROMs").child("b.txt")))
        }

    @Test
    fun `a case-only rename never asks the volume for the new name`() =
        runBlocking<Unit> {
            kit.close()
            kit = RenameTestKit(foldsUnannounced = true)
            kit.memory.putFile(kit.root.child("a.txt"), DATA)

            val id = kit.queue.enqueue(kit.rename(kit.root.child("a.txt"), "A.txt")).id()

            assertEquals(JobStatus.Done, kit.awaitEnd(id))
            assertFalse("A.txt" in kit.provider.asked)
        }

    @Test
    fun `another file with the same letters is a conflict on a case-sensitive volume`() =
        runBlocking<Unit> {
            kit.close()
            kit = RenameTestKit(caseInsensitive = false)
            kit.memory.putFile(kit.root.child("a.txt"), DATA)
            kit.memory.putFile(kit.root.child("A.txt"), byteArrayOf(9))

            val id = kit.queue.enqueue(kit.rename(kit.root.child("a.txt"), "A.txt")).id()
            kit.queue.answer(id, ConflictChoice.Skip)

            assertEquals(JobStatus.Done, kit.awaitEnd(id))
            assertEquals(listOf("A.txt", "a.txt"), kit.names())
            assertEquals(0, kit.provider.renames)
        }

    @Test
    fun `another file with the same letters stops the rename where the limits fold case`() =
        runBlocking<Unit> {
            kit.close()
            kit = RenameTestKit(caseInsensitive = true, keepsCaseApart = true)
            kit.memory.putFile(kit.root.child("a.txt"), DATA)
            kit.memory.putFile(kit.root.child("A.txt"), byteArrayOf(9))

            val id = kit.queue.enqueue(kit.rename(kit.root.child("a.txt"), "A.txt")).id()

            assertEquals(JobStatus.Failed, kit.awaitEnd(id))
            assertEquals(listOf("A.txt", "a.txt"), kit.names())
            assertEquals(0, kit.provider.renames)
        }

    @Test
    fun `an entry that already has the new name is not taken for another one`() =
        runBlocking<Unit> {
            kit.memory.putFile(kit.root.child("A.txt"), DATA)

            val id = kit.queue.enqueue(kit.rename(kit.root.child("a.txt"), "A.txt")).id()

            assertEquals(JobStatus.Done, kit.awaitEnd(id))
            assertEquals(listOf("A.txt"), kit.names())
        }

    @Test
    fun `a new name that the folder does not list fails the rename and puts the old name back`() =
        runBlocking<Unit> {
            kit.memory.putFile(kit.root.child("a.txt"), DATA)
            kit.provider.keepNameOnce = "a.TXT"
            kit.provider.hidesKeptName = true
            kit.provider.ignoreCaseOnly = false

            val id = kit.queue.enqueue(kit.rename(kit.root.child("a.txt"), "A.txt")).id()

            assertEquals(JobStatus.Failed, kit.awaitEnd(id))
            assertEquals(listOf("a.txt"), kit.names())
            assertEquals(null, kit.jobs.row(id).tempPath)
        }

    @Test
    fun `a second step that keeps another name puts the old name back`() =
        runBlocking<Unit> {
            kit.memory.putFile(kit.root.child("a.txt"), DATA)
            kit.provider.keepNameOnce = "A (1).txt"

            val id = kit.queue.enqueue(kit.rename(kit.root.child("a.txt"), "A.txt")).id()

            assertEquals(JobStatus.Failed, kit.awaitEnd(id))
            assertEquals(listOf("a.txt"), kit.names())
            assertEquals(null, kit.jobs.row(id).tempPath)
        }

    @Test
    fun `a pause while the first step runs still finishes the rename`() =
        runBlocking<Unit> {
            kit.memory.putFile(kit.root.child("a.txt"), DATA)
            val held = kit.provider.holdNextRename()

            val id = kit.queue.enqueue(kit.rename(kit.root.child("a.txt"), "A.txt")).id()
            held.awaitEntered()
            kit.queue.pause(id)
            held.release()

            kit.awaitEnd(id)
            assertEquals(listOf("A.txt"), kit.names())
        }

    @Test
    fun `a failed save after the first step still finishes the rename`() =
        runBlocking<Unit> {
            kit.memory.putFile(kit.root.child("a.txt"), DATA)
            kit.jobs.dao.failCursorSave = 2

            val id = kit.queue.enqueue(kit.rename(kit.root.child("a.txt"), "A.txt")).id()

            assertEquals(JobStatus.Done, kit.awaitEnd(id))
            assertEquals(listOf("A.txt"), kit.names())
        }

    @Test
    fun `a second step whose old name is taken too ends as Recovered at once`() =
        runBlocking<Unit> {
            kit.memory.putFile(kit.root.child("a.txt"), DATA)
            kit.provider.failRenamesTo += listOf("A.txt", "a.txt")

            val id = kit.queue.enqueue(kit.rename(kit.root.child("a.txt"), "A.txt")).id()

            assertEquals(JobStatus.Failed, kit.awaitEnd(id))
            assertEquals(listOf("Recovered ${id.value}"), kit.names())
            assertEquals(null, kit.jobs.row(id).tempPath)
        }

    @Test
    fun `a failed second step puts the old name back`() =
        runBlocking<Unit> {
            kit.memory.putFile(kit.root.child("a.txt"), DATA)
            kit.provider.failRenamesTo += "A.txt"

            val id = kit.queue.enqueue(kit.rename(kit.root.child("a.txt"), "A.txt")).id()

            assertEquals(JobStatus.Failed, kit.awaitEnd(id))
            assertEquals(listOf("a.txt"), kit.names())
            assertEquals(null, kit.jobs.row(id).tempPath)
        }

    @Test
    fun `a first step that reaches the disk but reports an error puts the old name back`() =
        runBlocking<Unit> {
            for (idAddressed in listOf(false, true)) {
                kit.close()
                kit = RenameTestKit(caseInsensitive = true, idAddressed = idAddressed)
                val plain = kit.root.child("a.txt")
                kit.memory.putFile(plain, DATA)
                val ref = (kit.memory.stat(plain) as FsResult.Ok).value.ref
                kit.provider.failAfterTempRename = true

                val id = kit.queue.enqueue(kit.rename(kit.root.child("a.txt", ref), "A.txt")).id()

                assertEquals(JobStatus.Failed, kit.awaitEnd(id))
                assertEquals(describe(FsError.Io("")), kit.jobs.row(id).error)
                assertEquals(listOf("a.txt"), kit.names())
                assertEquals(null, kit.jobs.row(id).tempPath)
            }
        }

    @Test
    fun `a first step that reports an error ends as Recovered when the old name is taken`() =
        runBlocking<Unit> {
            kit.memory.putFile(kit.root.child("a.txt"), DATA)
            kit.provider.failAfterTempRename = true
            val held = kit.provider.holdNextRename()

            val id = kit.queue.enqueue(kit.rename(kit.root.child("a.txt"), "A.txt")).id()
            held.awaitEntered()
            kit.memory.putFile(kit.root.child("a.txt"), byteArrayOf(9))
            held.release()

            assertEquals(JobStatus.Failed, kit.awaitEnd(id))
            assertEquals(listOf("Recovered ${id.value}", "a.txt"), kit.names())
            assertArrayEquals(DATA, kit.memory.bytesOf(kit.root.child("Recovered ${id.value}")))
            assertArrayEquals(byteArrayOf(9), kit.memory.bytesOf(kit.root.child("a.txt")))
            assertEquals(null, kit.jobs.row(id).tempPath)
        }

    @Test
    fun `a first step that reports an error keeps its record when no name can be given back`() =
        runBlocking<Unit> {
            kit.memory.putFile(kit.root.child("a.txt"), DATA)
            kit.provider.failAfterTempRename = true
            kit.provider.failRenamesTo += listOf("a.txt", "Recovered 1")

            val id = kit.queue.enqueue(kit.rename(kit.root.child("a.txt"), "A.txt")).id()

            assertEquals(JobStatus.Failed, kit.awaitEnd(id))
            assertNotNull(kit.jobs.row(id).tempPath)
            kit.recovery.onMount(RenameTestKit.VOLUME)
            assertEquals(listOf("A.txt"), kit.names())
        }

    @Test
    fun `a file an earlier install left under the temp name never replaces the renamed one`() =
        runBlocking<Unit> {
            kit.memory.putFile(kit.root.child("a.txt"), DATA)
            kit.memory.putFile(kit.root.child(".hemisphere-rename-1"), byteArrayOf(9))

            val id = kit.queue.enqueue(kit.rename(kit.root.child("a.txt"), "A.txt")).id()

            assertEquals(JobStatus.Failed, kit.awaitEnd(id))
            assertEquals(listOf("Recovered 1", "a.txt"), kit.names())
            assertArrayEquals(DATA, kit.memory.bytesOf(kit.root.child("a.txt")))
        }
}
