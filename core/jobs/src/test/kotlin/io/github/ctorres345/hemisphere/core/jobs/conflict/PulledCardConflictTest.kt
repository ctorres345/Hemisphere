package io.github.ctorres345.hemisphere.core.jobs.conflict

import io.github.ctorres345.hemisphere.core.fs.testing.FakeVolumeRepository
import io.github.ctorres345.hemisphere.core.fs.testing.FsCall
import io.github.ctorres345.hemisphere.core.fs.testing.InMemoryProvider
import io.github.ctorres345.hemisphere.core.jobs.JobQueue
import io.github.ctorres345.hemisphere.core.jobs.JobsTestKit
import io.github.ctorres345.hemisphere.core.jobs.VOLUME_GONE
import io.github.ctorres345.hemisphere.core.jobs.answer
import io.github.ctorres345.hemisphere.core.jobs.archiveOpener
import io.github.ctorres345.hemisphere.core.jobs.awaitConflict
import io.github.ctorres345.hemisphere.core.jobs.awaitStatus
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyJobRunner
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyTestKit.Companion.bytes
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyTestKit.Companion.copyRequest
import io.github.ctorres345.hemisphere.core.jobs.copy.TestProvider
import io.github.ctorres345.hemisphere.core.jobs.db.savedCursor
import io.github.ctorres345.hemisphere.core.jobs.id
import io.github.ctorres345.hemisphere.core.jobs.move.MoveJobRunner
import io.github.ctorres345.hemisphere.core.jobs.trash.TrashFolder
import io.github.ctorres345.hemisphere.core.jobs.waitFor
import io.github.ctorres345.hemisphere.core.model.Capabilities
import io.github.ctorres345.hemisphere.core.model.ConflictChoice.Replace
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.JobId
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobRequest
import io.github.ctorres345.hemisphere.core.model.JobStatus
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.model.encode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A card pulled around a conflict: nothing is given up, and the answer counts once it is back (HEM-48, HEM-50). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PulledCardConflictTest {
    private val memory = InMemoryProvider()
    private val provider = TestProvider(memory)
    private val volumes = FakeVolumeRepository(provider, internal).also { it.mount(card, provider) }
    private val kit = JobsTestKit()
    private val runners =
        mapOf(
            JobKind.Copy to CopyJobRunner(volumes, kit.oldFiles(volumes), archiveOpener(), Dispatchers.IO, 4, 8L),
            JobKind.Move to MoveJobRunner(volumes, kit.oldFiles(volumes), Dispatchers.IO, 4, 8L),
        )
    private val queue = kit.queue(runners, volumes)
    private val new = internal.child("a.txt")
    private val old = sd.child("a.txt")

    @After
    fun tearDown() = kit.close()

    @Test
    fun `a job that waits for an answer pauses with its question kept, and asks again when the card is back`() =
        runBlocking<Unit> {
            seed()
            val id = queue.enqueue(copyRequest(new, to = sd)).id()
            val asked = queue.awaitConflict(id)

            volumes.unmount(sd.volume)

            kit.waitFor { queue.state(id).let { it.status == JobStatus.Paused && it.error == VOLUME_GONE } }
            assertEquals(asked.details, queue.state(id).conflict?.details)
            volumes.mount(card, provider)
            queue.resume(id)
            queue.answer(id, Replace)
            queue.awaitStatus(id, JobStatus.Done)
            assertArrayEquals(bytes(20), memory.bytesOf(old))
        }

    @Test
    fun `a card pulled between the two steps of a Replace keeps the claim, and Resume ends it`() =
        runBlocking<Unit> {
            replaceInterruptedAt(FsCall.Rename, copyRequest(new, to = sd))
        }

    @Test
    fun `a card pulled as the old file goes to Trash leaves it there, and Resume replaces it`() =
        runBlocking<Unit> {
            replaceInterruptedAt(FsCall.Move, JobRequest(JobKind.Move, listOf(new), sd))
            assertNull(memory.bytesOf(new))
        }

    @Test
    fun `cancelling a Replace while its card is out records that it could not be settled`() =
        runBlocking<Unit> {
            val id = interruptedAt(FsCall.Rename, copyRequest(new, to = sd))
            volumes.unmount(sd.volume)

            queue.cancel(id)

            kit.waitFor { records(id).size == 2 }
            val (replaced, failed) = records(id)
            assertEquals("Replace" to "Failure", replaced.type to failed.type)
            assertEquals(old.encode(), failed.path)
        }

    @Test
    fun `cancelling a Replace while its card is pulled but not reported yet records it too`() =
        runBlocking<Unit> {
            val id = interruptedAt(FsCall.Move, copyRequest(new, to = sd))
            provider.beforeStat = { memory.failNext(FsCall.Stat, FsError.Io("pulled")) }

            queue.cancel(id)

            kit.waitFor { records(id).any { it.type == "Failure" && it.path == old.encode() } }
        }

    @Test
    fun `an old file that only seemed gone, as its card was pulled, outlives the cancel`() =
        runBlocking<Unit> {
            memory.putFile(new, bytes(20))
            memory.putFile(old, bytes(20, seed = 2))
            val id = queue.enqueue(JobRequest(JobKind.Move, listOf(new), sd)).id()
            queue.awaitConflict(id)
            provider.beforeStat = { path ->
                if (path == old || path == sd) memory.failNext(FsCall.Stat, FsError.NotFound)
            }
            memory.failNext(FsCall.Rename, FsError.Io("pulled"))
            queue.answer(id, Replace)
            kit.waitFor { queue.state(id).let { it.status == JobStatus.Paused && it.error == VOLUME_GONE } }
            provider.beforeStat = {}
            memory.delete(checkNotNull(kit.row(id).savedCursor().tempPath))

            queue.cancel(id)

            queue.awaitStatus(id, JobStatus.Cancelled)
            kit.waitFor { kit.row(id).savedCursor().tempPath == null }
            assertArrayEquals(bytes(20, seed = 2), memory.bytesOf(old))
        }

    private suspend fun replaceInterruptedAt(
        step: FsCall,
        request: JobRequest,
    ) {
        val id = interruptedAt(step, request)
        assertEquals(0, records(id).count { it.type == "Failure" })

        queue.resume(id)

        queue.awaitStatus(id, JobStatus.Done)
        assertArrayEquals(bytes(20), memory.bytesOf(old))
        val replaced = records(id).single { it.type == "Replace" }
        val trashed = TrashFolder(memory, sd).idFolder(replaced.detail.orEmpty()).child("a.txt")
        assertArrayEquals(bytes(5, seed = 2), memory.bytesOf(trashed))
    }

    private suspend fun interruptedAt(
        step: FsCall,
        request: JobRequest,
    ): JobId {
        seed()
        val id = queue.enqueue(request).id()
        queue.awaitConflict(id)
        val before = memory.callCount(step)
        memory.failNext(step, FsError.Io("pulled"))
        provider.beforeStat = { path ->
            if (path == sd && memory.callCount(step) > before) memory.failNext(FsCall.Stat, FsError.NotFound)
        }
        queue.answer(id, Replace)
        kit.waitFor { queue.state(id).let { it.status == JobStatus.Paused && it.error == VOLUME_GONE } }
        provider.beforeStat = {}
        return id
    }

    private fun seed() {
        memory.putFile(new, bytes(20))
        memory.putFile(old, bytes(5, seed = 2))
    }

    private suspend fun records(id: JobId) = kit.database.jobs().records(id.value)

    private fun JobQueue.state(id: JobId) = observe().value.first { it.id == id }

    private companion object {
        val internal: FsPath = FsPath.root(VolumeId("internal"))
        val sd: FsPath = FsPath.root(VolumeId("sd"))
        val hasTrash = Capabilities.NONE.copy(move = true)
        val card = Volume(sd.volume, "SD card", Volume.Kind.SdCard, capabilities = hasTrash)
    }
}
