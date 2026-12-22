package io.github.ctorres345.hemisphere.core.jobs.conflict

import io.github.ctorres345.hemisphere.core.fs.testing.FsCall
import io.github.ctorres345.hemisphere.core.jobs.answer
import io.github.ctorres345.hemisphere.core.jobs.awaitConflict
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyTestKit
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyTestKit.Companion.bytes
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyTestKit.Companion.copyRequest
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyTestKit.Companion.dst
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyTestKit.Companion.root
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyTestKit.Companion.src
import io.github.ctorres345.hemisphere.core.jobs.db.RecordEntity
import io.github.ctorres345.hemisphere.core.jobs.id
import io.github.ctorres345.hemisphere.core.jobs.move.MoveTestKit
import io.github.ctorres345.hemisphere.core.jobs.move.MoveTestKit.Companion.internal
import io.github.ctorres345.hemisphere.core.jobs.move.MoveTestKit.Companion.moveRequest
import io.github.ctorres345.hemisphere.core.jobs.move.MoveTestKit.Companion.sd
import io.github.ctorres345.hemisphere.core.jobs.trash.TrashFolder
import io.github.ctorres345.hemisphere.core.model.ConflictChoice.Replace
import io.github.ctorres345.hemisphere.core.model.ConflictChoice.Skip
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.JobStatus
import io.github.ctorres345.hemisphere.core.model.encode
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Replace removes the old file, to Trash where there is one, then puts the new file in its place (HEM-48). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ConflictReplaceTest {
    private val kit = CopyTestKit()
    private val old = dst.child("a.txt")
    private val new = src.child("a.txt")

    @After
    fun tearDown() = kit.close()

    @Test
    fun `on a volume with Trash the old file is in Trash and the new one in its place`() =
        runBlocking<Unit> {
            seed()
            val id = kit.enqueue(copyRequest(new))

            val asked = kit.queue.answer(id, Replace)

            assertFalse("no warning about losing the file", asked.permanent)
            assertEquals(JobStatus.Done, kit.awaitEnd(id))
            assertArrayEquals(bytes(20), kit.memory.bytesOf(old))
            val (record, undo) = kit.records(id)
            assertEquals("Replace" to old.encode(), record.type to record.path)
            assertEquals("UndoStep" to old.encode(), undo.type to undo.path)
            assertArrayEquals(bytes(5, seed = 2), kit.memory.bytesOf(trashed(record)))
            assertEquals(
                listOf(record.detail),
                kit.jobs.database
                    .trash()
                    .onVolume(root.volume.value)
                    .map { it.trashName },
            )
            assertEquals(listOf("a.txt"), kit.names(dst))
        }

    @Test
    fun `on a volume without Trash the question says permanent and the record has no Trash id`() =
        runBlocking<Unit> {
            val kit = MoveTestKit()
            kit.memory.putFile(internal.child("a.txt"), bytes(20))
            kit.memory.putFile(sd.child("a.txt"), bytes(5))
            val id = kit.enqueue(moveRequest(sd, internal.child("a.txt")))

            val asked = kit.queue.answer(id, Replace)

            assertTrue(asked.permanent)
            assertEquals(JobStatus.Done, kit.awaitEnd(id))
            assertArrayEquals(bytes(20), kit.memory.bytesOf(sd.child("a.txt")))
            assertEquals(listOf("a.txt"), kit.names(sd))
            val record = kit.records(id).first()
            assertEquals("Replace" to null, record.type to record.detail)
            kit.close()
        }

    @Test
    fun `when the rename after the removal fails, the old file is in Trash and the records show both steps`() =
        runBlocking<Unit> {
            seed()
            kit.memory.failNext(FsCall.Rename, FsError.ReadOnly)
            val id = kit.enqueue(copyRequest(new))

            kit.queue.answer(id, Replace)

            assertEquals(JobStatus.Failed, kit.awaitEnd(id))
            val (removed, failed) = kit.records(id)
            assertEquals("Replace" to old.encode(), removed.type to removed.path)
            assertEquals("Failure" to new.encode(), failed.type to failed.path)
            assertArrayEquals(bytes(5, seed = 2), kit.memory.bytesOf(trashed(removed)))
            assertNull(kit.entry(old))
            assertEquals("no temp file is left", emptyList<String>(), kit.names(dst))
        }

    @Test
    fun `the old file is kept when the new one could not be written`() =
        runBlocking<Unit> {
            seed()
            val id = kit.enqueue(copyRequest(new))
            kit.queue.awaitConflict(id)
            kit.provider.dropWrites = 2

            kit.queue.answer(id, Replace)

            assertEquals(JobStatus.Failed, kit.awaitEnd(id))
            assertEquals(listOf("Failure"), kit.records(id).map { it.type })
            assertArrayEquals(bytes(5, seed = 2), kit.memory.bytesOf(old))
            assertEquals(listOf("a.txt"), kit.names(dst))
        }

    @Test
    fun `a file that changed since the user agreed is asked about again, not removed`() =
        runBlocking<Unit> {
            seed()
            kit.provider.afterFirstRead = { kit.memory.putFile(old, bytes(7, seed = 3)) }
            val id = kit.enqueue(copyRequest(new))

            kit.queue.answer(id, Replace)
            val again = kit.queue.answer(id, Skip)

            assertEquals(7L, again.existing?.size)
            assertEquals(JobStatus.Done, kit.awaitEnd(id))
            assertEquals(listOf("Skip"), kit.records(id).map { it.type })
            assertArrayEquals(bytes(7, seed = 3), kit.memory.bytesOf(old))
            assertEquals(listOf("a.txt"), kit.names(dst))
        }

    @Test
    fun `a file that is to go to Trash is never deleted for good when Trash is gone`() =
        runBlocking<Unit> {
            seed()
            val id = kit.enqueue(copyRequest(new))
            kit.provider.afterFirstRead = { runBlocking { kit.loseTrash() } }

            assertFalse(kit.queue.answer(id, Replace).permanent)

            assertEquals(JobStatus.Failed, kit.awaitEnd(id))
            assertEquals(listOf("Failure"), kit.records(id).map { it.type })
            assertArrayEquals(bytes(5, seed = 2), kit.memory.bytesOf(old))
        }

    private fun seed() {
        kit.memory.putFile(new, bytes(20))
        kit.memory.putFile(old, bytes(5, seed = 2))
    }

    private fun trashed(record: RecordEntity): FsPath =
        TrashFolder(kit.memory, root).idFolder(record.detail.orEmpty()).child("a.txt")
}
