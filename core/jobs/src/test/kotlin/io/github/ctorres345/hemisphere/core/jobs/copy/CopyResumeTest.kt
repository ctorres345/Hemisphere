package io.github.ctorres345.hemisphere.core.jobs.copy

import io.github.ctorres345.hemisphere.core.jobs.JobCursor
import io.github.ctorres345.hemisphere.core.jobs.answer
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyTestKit.Companion.NOW
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyTestKit.Companion.OLD
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyTestKit.Companion.bytes
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyTestKit.Companion.copyRequest
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyTestKit.Companion.dst
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyTestKit.Companion.src
import io.github.ctorres345.hemisphere.core.model.ConflictChoice
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.JobId
import io.github.ctorres345.hemisphere.core.model.JobStatus
import io.github.ctorres345.hemisphere.core.model.decodeFsPath
import io.github.ctorres345.hemisphere.core.model.encode
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A paused or killed copy continues its file from the temp file's length, and a source that
 * changed restarts the file instead of mixing bytes (HEM-44).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CopyResumeTest {
    private val kit = CopyTestKit()
    private val source = bytes(40)
    private val file = src.child("a.bin")
    private val folder = dst.child("src")
    private val copied = folder.child("a.bin")

    @After
    fun tearDown() = kit.close()

    @Test
    fun `a job killed mid-file resumes from the temp length`() =
        runBlocking<Unit> {
            val id = killedMidFile(tempBytes = 12, bytesDone = 8)

            kit.queue.resume(id)

            assertEquals(JobStatus.Done, kit.awaitEnd(id))
            assertArrayEquals(source, kit.memory.bytesOf(copied))
            assertEquals(listOf(12L), kit.provider.readOffsets)
            assertEquals(listOf("a.bin"), kit.names(folder))
            assertEquals(OLD, kit.entry(copied)?.modified)
        }

    @Test
    fun `a temp file shorter than the saved length restarts the file`() =
        runBlocking<Unit> {
            val id = killedMidFile(tempBytes = 4, bytesDone = 8)

            kit.queue.resume(id)

            assertEquals(JobStatus.Done, kit.awaitEnd(id))
            assertArrayEquals(source, kit.memory.bytesOf(copied))
            assertEquals(listOf(0L), kit.provider.readOffsets)
            assertEquals(listOf("a.bin"), kit.names(folder))
        }

    @Test
    fun `a source changed while paused restarts that file`() =
        runBlocking<Unit> {
            val id = killedMidFile(tempBytes = 12, bytesDone = 8)
            val changed = bytes(40, seed = 9)
            kit.memory.putFile(file, changed, NOW)

            kit.queue.resume(id)

            assertEquals(JobStatus.Done, kit.awaitEnd(id))
            assertArrayEquals(changed, kit.memory.bytesOf(copied))
            assertEquals(listOf(0L), kit.provider.readOffsets)
            assertEquals(listOf("a.bin"), kit.names(folder))
        }

    @Test
    fun `a source changed during the copy restarts that file and never lands mixed`() =
        runBlocking<Unit> {
            kit.memory.putFile(file, source, OLD)
            kit.memory.addFolder(dst)
            val changed = bytes(40, seed = 9)
            kit.provider.afterFirstRead = { kit.memory.putFile(file, changed, NOW) }

            val (id, status) = kit.copyAndWait(copyRequest(src))

            assertEquals(JobStatus.Done, status)
            assertArrayEquals(changed, kit.memory.bytesOf(copied))
            assertEquals(listOf(0L, 0L), kit.provider.readOffsets)
            assertEquals(emptyList<Any>(), kit.records(id))
            assertEquals(listOf("a.bin"), kit.names(folder))
        }

    @Test
    fun `a checkpoint saves only bytes the sink was flushed with`() =
        runBlocking<Unit> {
            kit.memory.putFile(file, source, OLD)
            kit.memory.addFolder(dst)
            val gate = ReadGate(after = 0).also { kit.provider.gate = it }
            val id = kit.enqueue(copyRequest(src))
            withTimeout(CopyTestKit.TIMEOUT_MS) { gate.reached.await() }
            val seen = mutableListOf<Pair<Long, Long>>()
            kit.provider.beforeFlush = {
                val saved = runBlocking { kit.jobs.row(id).cursorBytes }
                synchronized(seen) { seen += saved to kit.provider.flushedBytes.get() }
            }

            gate.release()

            assertEquals(JobStatus.Done, kit.awaitEnd(id))
            assertArrayEquals(source, kit.memory.bytesOf(copied))
            assertTrue("flushes $seen", seen.size >= 2)
            assertTrue(
                "saved ahead of a flush: $seen",
                seen.all { (saved, flushed) ->
                    saved <= flushed.coerceAtLeast(0)
                },
            )
        }

    @Test
    fun `a file renamed in place before the cursor was saved is not copied again`() =
        runBlocking<Unit> {
            val id = killedMidFile(tempBytes = null, bytesDone = 8)
            kit.memory.putFile(copied, source, OLD)

            kit.queue.resume(id)

            assertEquals(JobStatus.Done, kit.awaitEnd(id))
            assertEquals(emptyList<Long>(), kit.provider.readOffsets)
            assertEquals(emptyList<Any>(), kit.records(id))
        }

    @Test
    fun `a small file renamed in place with no saved temp path counts as copied`() =
        runBlocking<Unit> {
            val id = killedMidFile(tempBytes = null, bytesDone = 0, savedTemp = false)
            kit.memory.putFile(copied, source, OLD)

            kit.queue.resume(id)

            assertEquals(JobStatus.Done, kit.awaitEnd(id))
            assertEquals(emptyList<Any>(), kit.records(id))
            assertArrayEquals(source, kit.memory.bytesOf(copied))
            assertEquals(listOf("a.bin"), kit.names(folder))
        }

    @Test
    fun `a file of another size under the name is a conflict on resume`() =
        runBlocking<Unit> {
            val id = killedMidFile(tempBytes = null, bytesDone = 0, savedTemp = false)
            kit.memory.putFile(copied, bytes(3), OLD)

            kit.queue.resume(id)
            kit.queue.answer(id, ConflictChoice.Skip)

            assertEquals(JobStatus.Done, kit.awaitEnd(id))
            assertEquals(listOf("Skip"), kit.records(id).map { it.type })
            assertEquals(listOf("a.bin"), kit.names(folder))
        }

    @Test
    fun `a pause lands at a chunk boundary and resume continues from there`() =
        runBlocking<Unit> {
            kit.memory.putFile(file, source, OLD)
            kit.memory.addFolder(dst)
            val gate = ReadGate(after = 8).also { kit.provider.gate = it }
            val id = kit.enqueue(copyRequest(src))
            withTimeout(CopyTestKit.TIMEOUT_MS) { gate.reached.await() }

            kit.queue.pause(id)
            gate.release()
            kit.awaitStatus(id, JobStatus.Paused)

            val row = kit.jobs.row(id)
            val temp = (decodeFsPath(checkNotNull(row.tempPath)) as FsResult.Ok).value
            assertEquals(
                row.cursorBytes,
                kit.memory
                    .bytesOf(temp)
                    ?.size
                    ?.toLong(),
            )
            assertTrue("saved ${row.cursorBytes}", row.cursorBytes >= 8)
            assertEquals("0/src/a.bin", row.cursorItem)

            kit.queue.resume(id)

            assertEquals(JobStatus.Done, kit.awaitEnd(id))
            assertArrayEquals(source, kit.memory.bytesOf(copied))
            assertEquals(listOf(0L, row.cursorBytes), kit.provider.readOffsets)
            assertEquals(listOf("a.bin"), kit.names(folder))
        }

    @Test
    fun `files added while a job was stopped do not shift where it resumes`() =
        runBlocking<Unit> {
            listOf("a.bin", "b.bin", "c.bin").forEach { kit.memory.putFile(src.child(it), bytes(5)) }
            kit.memory.putFile(folder.child("a.bin"), bytes(5))
            kit.memory.putFile(folder.child("b.bin"), bytes(5))
            val id = kit.jobs.saved(copyRequest(src), JobStatus.Paused)
            kit.jobs.database.openHelper.writableDatabase.execSQL(
                "UPDATE jobs SET cursor_last_item = '0/src/b.bin' WHERE id = ${id.value}",
            )
            // New files on both sides of the saved position, as another app could add them.
            kit.memory.putFile(src.child("a0.bin"), bytes(5))
            kit.memory.putFile(src.child("z.bin"), bytes(5))

            kit.queue.resume(id)

            assertEquals(JobStatus.Done, kit.awaitEnd(id))
            assertEquals(listOf("a.bin", "b.bin", "c.bin", "z.bin"), kit.names(folder))
            assertEquals(emptyList<Any>(), kit.records(id))
        }

    @Test
    fun `without resume on a provider the paused file starts over`() =
        runBlocking<Unit> {
            val id = killedMidFile(tempBytes = 12, bytesDone = 8)
            kit.memory.capabilities = kit.memory.capabilities.copy(resume = false)

            kit.queue.resume(id)

            assertEquals(JobStatus.Done, kit.awaitEnd(id))
            assertArrayEquals(source, kit.memory.bytesOf(copied))
            assertEquals(listOf(0L), kit.provider.readOffsets)
            assertEquals(listOf("a.bin"), kit.names(folder))
        }

    /**
     * Saves a Paused copy as a killed run leaves it: `dst/src` made, `a.bin` in progress with a temp
     * file of [tempBytes] bytes of the source (none for `null`) and [bytesDone] saved.
     */
    private suspend fun killedMidFile(
        tempBytes: Int?,
        bytesDone: Long,
        savedTemp: Boolean = true,
    ): JobId {
        kit.memory.putFile(file, source, OLD)
        kit.memory.addFolder(folder)
        val id = kit.jobs.saved(copyRequest(src), JobStatus.Paused)
        val temp = folder.child(".hemisphere-part-${id.value}-1")
        tempBytes?.let { kit.memory.putFile(temp, source.copyOf(it)) }
        val cursor =
            JobCursor(
                lastItem = "0/src",
                bytesDone = bytesDone,
                tempCounter = 1,
                tempPath = temp.takeIf { savedTemp },
                currentItem = "0/src/a.bin".takeIf { savedTemp },
                sourceSize = source.size.toLong().takeIf { savedTemp },
                sourceModified = OLD.toEpochMilli().takeIf { savedTemp },
            )
        kit.jobs.database.openHelper.writableDatabase.execSQL(
            "UPDATE jobs SET cursor_last_item = ?, cursor_bytes = ?, temp_counter = ?, temp_path = ?, " +
                "cursor_item = ?, cursor_source_size = ?, cursor_source_modified = ? WHERE id = ?",
            arrayOf<Any?>(
                cursor.lastItem,
                cursor.bytesDone,
                cursor.tempCounter,
                cursor.tempPath?.encode(),
                cursor.currentItem,
                cursor.sourceSize,
                cursor.sourceModified,
                id.value,
            ),
        )
        if (savedTemp) assertNotNull(kit.jobs.row(id).tempPath)
        return id
    }
}
