package io.github.ctorres345.hemisphere.core.jobs.copy

import io.github.ctorres345.hemisphere.core.fs.testing.FsCall
import io.github.ctorres345.hemisphere.core.jobs.answer
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyTestKit.Companion.bytes
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyTestKit.Companion.copyRequest
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyTestKit.Companion.dst
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyTestKit.Companion.root
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyTestKit.Companion.src
import io.github.ctorres345.hemisphere.core.jobs.waitFor
import io.github.ctorres345.hemisphere.core.model.ConflictChoice
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.JobId
import io.github.ctorres345.hemisphere.core.model.JobProgress
import io.github.ctorres345.hemisphere.core.model.JobStatus
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A copy that cannot fit pauses with `NoSpace` and goes on once there is room (HEM-45). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CopySpaceCheckTest {
    private val kit = CopyTestKit()
    private val copied = dst.child("src")

    @After
    fun tearDown() = kit.close()

    @Test
    fun `a job larger than the free space pauses once counting ends and resumes when it fits`() =
        runBlocking<Unit> {
            val id = pausedByCountInFirstOfTwoFilesThatOnlyFitAlone()

            assertPausedForSpace(id)
            assertEquals(2L to 800L, kit.state().progress.let { it.itemsTotal to it.bytesTotal })
            assertStoppedInsideFirstFile()

            kit.memory.setCapacity(root.volume, null)
            kit.queue.resume(id)

            assertEquals(JobStatus.Done, kit.awaitEnd(id))
            assertEquals(listOf("a.bin", "b.bin"), kit.names(dst))
            assertArrayEquals(bytes(400), kit.memory.bytesOf(dst.child("a.bin")))
            assertTrue("offsets ${kit.provider.readOffsets}", kit.provider.readOffsets[1] > 0)
            assertEquals(2L to 800L, kit.state().progress.let { it.itemsDone to it.bytesDone })
        }

    @Test
    fun `a resume without room for the rest pauses again and keeps what was copied`() =
        runBlocking<Unit> {
            val id = pausedByCountInFirstOfTwoFilesThatOnlyFitAlone()
            val temp = kit.names(dst)
            val saved = kit.jobs.row(id).cursorBytes
            kit.memory.setCapacity(root.volume, 800 + saved + 1)

            kit.queue.resume(id)
            kit.jobs.waitFor { kit.state().let { it.status == JobStatus.Paused && it.error != null } }

            assertPausedForSpace(id)
            assertEquals(temp, kit.names(dst))
            assertEquals(saved, kit.jobs.row(id).cursorBytes)
        }

    @Test
    fun `a file larger than the free space pauses before it is opened, with counting still going`() =
        runBlocking<Unit> {
            seed("sub.bin" to 4, free = 10)
            kit.memory.putFile(root.child("big.bin"), bytes(20))
            kit.memory.setCapacity(root.volume, 24 + 10)
            kit.provider.holdCountAt(src)

            val id = kit.enqueue(copyRequest(root.child("big.bin"), src))
            kit.awaitStatus(id, JobStatus.Paused)

            assertPausedForSpace(id)
            assertEquals(0, kit.memory.callCount(FsCall.OpenWrite))
            assertEquals(emptyList<String>(), kit.names(dst))
        }

    @Test
    fun `a write that finds the volume full pauses the job although free space said it fits`() =
        runBlocking<Unit> {
            seed("a.bin" to 20, "b.bin" to 40, free = 30)
            kit.provider.claimsFreeSpace = true

            val id = kit.enqueue(copyRequest(src))
            kit.awaitStatus(id, JobStatus.Paused)

            assertPausedForSpace(id)
            assertEquals(listOf("a.bin"), kit.names(copied))

            kit.memory.setCapacity(root.volume, null)
            kit.queue.resume(id)

            assertEquals(JobStatus.Done, kit.awaitEnd(id))
            assertArrayEquals(bytes(40), kit.memory.bytesOf(copied.child("b.bin")))
            assertEquals(emptyList<Any>(), kit.records(id))
        }

    @Test
    fun `bytes of a continued file are not counted twice when a full volume throws it away`() =
        runBlocking<Unit> {
            val id = pausedByCountInFirstOfTwoFilesThatOnlyFitAlone()
            val saved = kit.jobs.row(id).cursorBytes
            kit.provider.claimsFreeSpace = true
            kit.memory.setCapacity(root.volume, 800 + saved + 8)
            kit.queue.resume(id)
            kit.jobs.waitFor { kit.state().let { it.status == JobStatus.Paused && it.error != null } }
            assertEquals(emptyList<String>(), kit.names(dst))
            assertEquals(0L, kit.state().progress.bytesDone)

            kit.memory.setCapacity(root.volume, null)
            kit.queue.resume(id)

            assertEquals(JobStatus.Done, kit.awaitEnd(id))
            assertEquals(800L, kit.state().progress.bytesDone)
        }

    @Test
    fun `a file that has to start over on resume counts its bytes once`() =
        runBlocking<Unit> {
            val id = pausedByCountInFirstOfTwoFilesThatOnlyFitAlone()
            kit.memory.capabilities = kit.memory.capabilities.copy(resume = false)
            kit.memory.setCapacity(root.volume, null)

            kit.queue.resume(id)

            assertEquals(JobStatus.Done, kit.awaitEnd(id))
            assertEquals(JobProgress(2, 2, 800, 800), kit.state().progress)
        }

    @Test
    fun `a rename that finds the volume full pauses and counts the file's bytes once`() =
        runBlocking<Unit> {
            seed("a.bin" to 40, free = 400)
            kit.memory.failNext(FsCall.Rename, FsError.NoSpace)
            val id = kit.enqueue(copyRequest(src))
            kit.awaitStatus(id, JobStatus.Paused)
            assertPausedForSpace(id)

            kit.queue.resume(id)

            assertEquals(JobStatus.Done, kit.awaitEnd(id))
            assertEquals(40L, kit.state().progress.bytesDone)
        }

    @Test
    fun `a half copied file whose source is gone on resume leaves no bytes in the progress`() =
        runBlocking<Unit> {
            val id = pausedByCountInFirstOfTwoFilesThatOnlyFitAlone()
            kit.memory.delete(src.child("a.bin"))
            kit.memory.setCapacity(root.volume, null)

            kit.queue.resume(id)

            assertEquals(JobStatus.Done, kit.awaitEnd(id))
            assertEquals(400L, kit.state().progress.bytesDone)
        }

    @Test
    fun `skipped files need no room, so a copy can be run again to fill the gaps`() =
        runBlocking<Unit> {
            seed("a.bin" to 400, "sub/b.bin" to 400, "sub/c.bin" to 100, free = 0)
            kit.memory.putFile(copied.child("a.bin"), bytes(1))
            kit.memory.putFile(copied.child("sub").child("b.bin"), bytes(1))
            kit.memory.setCapacity(root.volume, 902 + 500)
            kit.slowUntilCounted()

            val (id, status) = kit.copyAndWait(copyRequest(src), ConflictChoice.Skip)

            assertEquals(JobStatus.Done, status)
            assertEquals(listOf("Skip", "Skip"), kit.records(id).map { it.type })
            assertEquals(listOf("b.bin", "c.bin"), kit.names(copied.child("sub")))
            assertEquals(JobProgress(3, 3, 100, 100), kit.state().progress)
        }

    @Test
    fun `a half copied last file whose source is gone on resume leaves no bytes in the progress`() =
        runBlocking<Unit> {
            seed("a.bin" to 400, free = 600)
            val gate = ReadGate(after = 100).also { kit.provider.gate = it }
            val id = kit.enqueue(copyRequest(src.child("a.bin")))
            gate.reached.await()
            kit.queue.pause(id)
            gate.release()
            kit.awaitStatus(id, JobStatus.Paused)
            assertTrue(kit.state().progress.bytesDone > 0)
            kit.memory.delete(src.child("a.bin"))

            kit.queue.resume(id)
            kit.awaitEnd(id)

            assertEquals(0L, kit.state().progress.bytesDone)
        }

    @Test
    fun `a folder skipped after the totals show is taken off them`() =
        runBlocking<Unit> {
            seed("a.bin" to 400, "b/x.bin" to 50, "b/y.bin" to 50, free = 5000)
            kit.memory.putFile(copied.child("b"), bytes(1))
            kit.slowUntilCounted()

            val (_, status) = kit.copyAndWait(copyRequest(src), ConflictChoice.Skip)

            assertEquals(JobStatus.Done, status)
            assertEquals(JobProgress(2, 2, 400, 400), kit.state().progress)
        }

    @Test
    fun `a folder that finds the volume full pauses the job and keeps its totals`() =
        runBlocking<Unit> {
            seed("a.bin" to 400, "b/x.bin" to 50, free = 5000)
            kit.memory.addFolder(copied)
            kit.slowUntilCounted()
            kit.memory.failNext(FsCall.CreateDirectory, FsError.AlreadyExists)
            kit.memory.failNext(FsCall.CreateDirectory, FsError.NoSpace)
            val id = kit.enqueue(copyRequest(src))
            kit.awaitStatus(id, JobStatus.Paused)

            assertPausedForSpace(id)
            assertEquals(JobProgress(1, 2, 400, 450), kit.state().progress)

            kit.queue.resume(id)

            assertEquals(JobStatus.Done, kit.awaitEnd(id))
            assertEquals(JobProgress(2, 2, 450, 450), kit.state().progress)
        }

    @Test
    fun `a taken name larger than the free space can be skipped and the rest copies`() = assertTakenBigFileIsPassed()

    @Test
    fun `a taken name can be skipped and the rest copies when only the write finds the volume full`() {
        kit.provider.claimsFreeSpace = true
        assertTakenBigFileIsPassed()
    }

    @Test
    fun `a half copied file whose name was taken meanwhile asks instead of waiting for room`() =
        runBlocking<Unit> {
            val id = pausedByCountInFirstOfTwoFilesThatOnlyFitAlone()
            val saved = kit.jobs.row(id).cursorBytes
            kit.memory.putFile(dst.child("a.bin"), bytes(1))
            kit.memory.setCapacity(root.volume, 801 + saved + 10)

            kit.queue.resume(id)
            kit.queue.answer(id, ConflictChoice.Skip)
            kit.jobs.waitFor { kit.state().let { it.status == JobStatus.Paused && it.progress.itemsDone == 1L } }

            assertEquals(listOf("Skip"), kit.records(id).map { it.type })
            assertEquals(listOf("a.bin"), kit.names(dst))
            assertEquals(0L, kit.state().progress.bytesDone)
        }

    @Test
    fun `what is inside a skipped folder needs no space`() =
        runBlocking<Unit> {
            seed("z.bin" to 400, free = 1000)
            kit.memory.putFile(src.child("a").child("huge.bin"), bytes(5000))
            kit.memory.putFile(copied.child("a"), bytes(1))
            kit.memory.setCapacity(root.volume, 5401 + 600)
            kit.slowUntilCounted()

            val (id, status) = kit.copyAndWait(copyRequest(src), ConflictChoice.Skip)

            assertEquals(JobStatus.Done, status)
            assertEquals("Skip", kit.records(id).single().type)
            val progress = kit.state().progress
            assertEquals(2L to 2L, progress.itemsDone to progress.itemsTotal)
            assertEquals(400L, progress.bytesTotal)
        }

    private suspend fun pausedByCountInFirstOfTwoFilesThatOnlyFitAlone(): JobId {
        seed("a.bin" to 400, "b.bin" to 400, free = 600)
        val counting = kit.provider.holdCountAt(src.child("b.bin"))
        kit.provider.beforeFlush = {
            counting.released.complete(Unit)
            if (kit.state().progress.bytesTotal == null) Thread.sleep(20)
        }
        val id = kit.enqueue(copyRequest(src.child("a.bin"), src.child("b.bin")))
        kit.awaitStatus(id, JobStatus.Paused)
        return id
    }

    private suspend fun assertStoppedInsideFirstFile() {
        val temp = kit.names(dst).single()
        assertTrue(temp, temp.startsWith(".hemisphere-part-"))
    }

    private fun seed(
        vararg files: Pair<String, Int>,
        free: Long,
    ) {
        files.forEach { (name, size) ->
            kit.memory.putFile(name.split("/").fold(src) { path, part -> path.child(part) }, bytes(size))
        }
        kit.memory.addFolder(dst)
        kit.memory.setCapacity(root.volume, files.sumOf { it.second } + free)
    }

    private fun assertTakenBigFileIsPassed() =
        runBlocking<Unit> {
            seed("a.bin" to 400, "b.bin" to 50, free = 100)
            kit.memory.putFile(copied.child("a.bin"), bytes(1))

            val (id, status) = kit.copyAndWait(copyRequest(src), ConflictChoice.Skip)

            assertEquals(JobStatus.Done, status)
            assertEquals(listOf("Skip"), kit.records(id).map { it.type })
            assertEquals(listOf("a.bin", "b.bin"), kit.names(copied))
            assertArrayEquals(bytes(50), kit.memory.bytesOf(copied.child("b.bin")))
        }

    private suspend fun assertPausedForSpace(id: JobId) {
        assertEquals("NoSpace", kit.state().error)
        assertEquals("NoSpace", kit.jobs.row(id).error)
        assertEquals(emptyList<Any>(), kit.records(id))
    }
}
