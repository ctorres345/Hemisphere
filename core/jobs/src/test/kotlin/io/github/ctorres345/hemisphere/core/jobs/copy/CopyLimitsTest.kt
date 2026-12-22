package io.github.ctorres345.hemisphere.core.jobs.copy

import io.github.ctorres345.hemisphere.core.fs.testing.file
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyTestKit.Companion.bytes
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyTestKit.Companion.copyRequest
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyTestKit.Companion.dst
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyTestKit.Companion.root
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyTestKit.Companion.src
import io.github.ctorres345.hemisphere.core.jobs.db.RecordEntity
import io.github.ctorres345.hemisphere.core.model.ConflictChoice
import io.github.ctorres345.hemisphere.core.model.JobStatus
import io.github.ctorres345.hemisphere.core.model.VolumeLimits
import io.github.ctorres345.hemisphere.core.model.encode
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What a FAT32 destination refuses is recorded and skipped before a byte of it is written (HEM-45). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CopyLimitsTest {
    private val kit = CopyTestKit(VolumeLimits.FAT32)
    private val copied = dst.child("src")

    @After
    fun tearDown() = kit.close()

    @Test
    fun `a 5 GB file to FAT32 is recorded as too large and the rest copies`() =
        runBlocking<Unit> {
            kit.memory.addFolder(src, file("big.iso", FIVE_GB))
            kit.memory.putFile(src.child("a.bin"), bytes(5))
            kit.memory.putFile(src.child("z.bin"), bytes(6))
            kit.memory.addFolder(dst)

            val (id, status) = kit.copyAndWait(copyRequest(src))

            assertEquals(JobStatus.Done, status)
            assertEquals(listOf(src.child("big.iso").encode() to "FileTooLarge"), failures(kit.records(id)))
            assertEquals(listOf("a.bin", "z.bin"), kit.names(copied))
            assertArrayEquals(bytes(6), kit.memory.bytesOf(copied.child("z.bin")))
        }

    @Test
    fun `a name with a colon to FAT32 is recorded as invalid and the rest copies`() =
        runBlocking<Unit> {
            kit.memory.putFile(src.child("a:b.bin"), bytes(4))
            kit.memory.putFile(src.child("c.bin"), bytes(5))
            kit.memory.addFolder(dst)

            val (id, status) = kit.copyAndWait(copyRequest(src))

            assertEquals(JobStatus.Done, status)
            assertEquals(listOf(src.child("a:b.bin").encode() to "InvalidName"), failures(kit.records(id)))
            assertEquals(listOf("c.bin"), kit.names(copied))
        }

    @Test
    fun `a folder with a refused name is one failure and nothing inside it is copied`() =
        runBlocking<Unit> {
            kit.memory.putFile(src.child("a:b").child("x.bin"), bytes(4))
            kit.memory.putFile(src.child("c.bin"), bytes(5))
            kit.memory.addFolder(dst)

            val (id, status) = kit.copyAndWait(copyRequest(src))

            assertEquals(JobStatus.Done, status)
            assertEquals(listOf(src.child("a:b").encode() to "InvalidName"), failures(kit.records(id)))
            assertEquals(listOf("c.bin"), kit.names(copied))
        }

    @Test
    fun `a job resumed right after a refused folder does not make that folder`() =
        runBlocking<Unit> {
            kit.memory.putFile(src.child("a:b").child("x.bin"), bytes(4))
            kit.memory.putFile(src.child("c.bin"), bytes(5))
            kit.memory.addFolder(copied)
            val id = kit.jobs.saved(copyRequest(src), JobStatus.Paused)
            kit.jobs.database.openHelper.writableDatabase.execSQL(
                "UPDATE jobs SET cursor_last_item = '0/src/a:b', items_done = 1 WHERE id = ${id.value}",
            )

            kit.queue.resume(id)

            assertEquals(JobStatus.Done, kit.awaitEnd(id))
            assertEquals(listOf("c.bin"), kit.names(copied))
            assertEquals(emptyList<Any>(), kit.records(id))
        }

    @Test
    fun `a folder refused only since the last run is recorded, not dropped in silence`() =
        runBlocking<Unit> {
            kit.memory.putFile(src.child("a:b").child("x.bin"), bytes(4))
            kit.memory.putFile(src.child("a:b").child("y.bin"), bytes(4))
            kit.memory.putFile(src.child("c.bin"), bytes(5))
            kit.memory.addFolder(copied)
            val id = kit.jobs.saved(copyRequest(src), JobStatus.Paused)
            kit.jobs.database.openHelper.writableDatabase.execSQL(
                "UPDATE jobs SET cursor_last_item = '0/src/a:b/x.bin', items_done = 1 WHERE id = ${id.value}",
            )

            kit.queue.resume(id)

            assertEquals(JobStatus.Done, kit.awaitEnd(id))
            assertEquals(listOf(src.child("a:b").encode() to "InvalidName"), failures(kit.records(id)))
            assertEquals(listOf("c.bin"), kit.names(copied))
        }

    @Test
    fun `a refused root fails the job when there is nothing else`() =
        runBlocking<Unit> {
            kit.memory.addFolder(root, file("big.iso", FIVE_GB))
            kit.memory.addFolder(dst)

            val (_, status) = kit.copyAndWait(copyRequest(root.child("big.iso")))

            assertEquals(JobStatus.Failed, status)
            assertEquals("Nothing could be copied: FileTooLarge", kit.state().error)
            assertNull(kit.entry(dst.child("big.iso")))
        }

    @Test
    fun `a refused file needs no space and its bytes are not in the total`() =
        runBlocking<Unit> {
            kit.memory.addFolder(src, file("big.iso", FIVE_GB))
            kit.memory.putFile(src.child("z.bin"), bytes(400))
            kit.memory.addFolder(dst)
            kit.memory.setCapacity(root.volume, FIVE_GB + 400 + 500)
            kit.slowUntilCounted()

            val (_, status) = kit.copyAndWait(copyRequest(src))

            assertEquals(JobStatus.Done, status)
            val progress = kit.state().progress
            assertEquals(2L to 2L, progress.itemsDone to progress.itemsTotal)
            assertEquals(400L to 400L, progress.bytesDone to progress.bytesTotal)
        }

    @Test
    fun `a skipped name taken in another case needs no room either`() =
        runBlocking<Unit> {
            kit.memory.putFile(src.child("roms").child("A.bin"), bytes(400))
            kit.memory.putFile(src.child("roms").child("b.bin"), bytes(400))
            kit.memory.putFile(copied.child("ROMS").child("a.bin"), bytes(1))
            kit.memory.setCapacity(root.volume, 801 + 600)
            kit.slowUntilCounted()

            val (id, status) = kit.copyAndWait(copyRequest(src), ConflictChoice.Skip)

            assertEquals(JobStatus.Done, status)
            assertEquals(listOf("Skip"), kit.records(id).map { it.type })
            assertEquals(listOf("a.bin", "b.bin"), kit.names(copied.child("ROMS")))
        }

    private fun failures(records: List<RecordEntity>) = records.map { it.path to it.detail }

    private companion object {
        const val FIVE_GB = 5L * 1024 * 1024 * 1024
    }
}
