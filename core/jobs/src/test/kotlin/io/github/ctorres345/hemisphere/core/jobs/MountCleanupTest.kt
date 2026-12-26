package io.github.ctorres345.hemisphere.core.jobs

import io.github.ctorres345.hemisphere.core.fs.testing.FakeVolumeRepository
import io.github.ctorres345.hemisphere.core.fs.testing.FsCall
import io.github.ctorres345.hemisphere.core.fs.testing.InMemoryProvider
import io.github.ctorres345.hemisphere.core.jobs.db.toEntity
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.JobId
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobRequest
import io.github.ctorres345.hemisphere.core.model.JobStatus
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.model.encode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Mounting a volume deletes the temp files of jobs that cannot resume, and only those (HEM-50). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MountCleanupTest {
    private val memory = InMemoryProvider()
    private val volumes = FakeVolumeRepository(memory, internal).also { it.mount(card, memory) }
    private val kit = JobsTestKit()
    private val leftovers = kit.leftovers(volumes)

    @After
    fun tearDown() = kit.close()

    @Test
    fun `mounting deletes the temps of finished jobs and keeps those of jobs that can resume`() =
        runBlocking<Unit> {
            val finished = listOf(JobStatus.Done, JobStatus.Failed, JobStatus.Cancelled).map { jobWithTempOnCard(it) }
            val resumable =
                listOf(JobStatus.Paused, JobStatus.Queued, JobStatus.Running, JobStatus.WaitingForConflict)
                    .map { jobWithTempOnCard(it) }
            val unrecorded = sd.child(".hemisphere-part-99-1").also { memory.putFile(it, DATA) }

            assertTrue(leftovers.onMount(sd.volume))

            finished.forEach { (id, temp) ->
                assertNull(memory.bytesOf(temp))
                assertNull(kit.row(id).tempPath)
            }
            resumable.forEach { (id, temp) ->
                assertNotNull(memory.bytesOf(temp))
                assertEquals(temp.encode(), kit.row(id).tempPath)
            }
            assertNotNull(memory.bytesOf(unrecorded))
        }

    @Test
    fun `mounting deletes the temps of every kind of job that writes one`() =
        runBlocking<Unit> {
            val writing = JobKind.entries.filter { it.writesCopies } + JobKind.Move + JobKind.Undo
            val left = writing.map { jobWithTempOnCard(JobStatus.Cancelled, it) }

            assertTrue(leftovers.onMount(sd.volume))

            left.forEach { (id, temp) ->
                assertNull(memory.bytesOf(temp))
                assertNull(kit.row(id).tempPath)
            }
        }

    @Test
    fun `the mount scan cleans a card when it comes back`() =
        runBlocking<Unit> {
            volumes.unmount(sd.volume)
            val (_, temp) = jobWithTempOnCard(JobStatus.Cancelled)
            MountScan({ volumes }, { setOf(leftovers) }, Dispatchers.IO).start()

            volumes.mount(card, memory)

            kit.waitFor { memory.bytesOf(temp) == null }
        }

    @Test
    fun `a temp path a resumable job also names is kept`() =
        runBlocking<Unit> {
            val (_, temp) = jobWithTempOnCard(JobStatus.Cancelled)
            save(JobStatus.Paused, temp)

            leftovers.onMount(sd.volume)

            assertNotNull(memory.bytesOf(temp))
        }

    @Test
    fun `only temps on the mounted volume are touched`() =
        runBlocking<Unit> {
            val elsewhere = internal.child(".hemisphere-part-1-1").also { memory.putFile(it, DATA) }
            save(JobStatus.Cancelled, elsewhere)

            leftovers.onMount(sd.volume)

            assertNotNull(memory.bytesOf(elsewhere))
        }

    @Test
    fun `a saved path that no longer has a temp name is never deleted`() =
        runBlocking<Unit> {
            val file = sd.child("photo.jpg").also { memory.putFile(it, DATA) }
            val id = save(JobStatus.Cancelled, file)

            assertTrue(leftovers.onMount(sd.volume))

            assertNotNull(memory.bytesOf(file))
            assertNull(kit.row(id).tempPath)
        }

    @Test
    fun `a temp the volume cannot delete yet is kept in the row and tried again`() =
        runBlocking<Unit> {
            val (id, temp) = jobWithTempOnCard(JobStatus.Cancelled)
            memory.failNext(FsCall.Delete, FsError.Io("busy"))

            assertFalse(leftovers.onMount(sd.volume))
            assertEquals(temp.encode(), kit.row(id).tempPath)

            assertTrue(leftovers.onMount(sd.volume))
            assertNull(memory.bytesOf(temp))
        }

    @Test
    fun `the scan waits for the runner of a job that was just cancelled`() =
        runBlocking<Unit> {
            val cleaning = CompletableDeferred<Unit>()
            val goOn = CompletableDeferred<Unit>()
            val runner =
                object : JobRunner {
                    override suspend fun run(job: JobContext) = Unit

                    override suspend fun discard(
                        request: JobRequest,
                        cursor: JobCursor,
                    ) {
                        cleaning.complete(Unit)
                        goOn.await()
                    }
                }
            val (id, temp) = jobWithTempOnCard(JobStatus.Paused)
            val shared = kit.leftovers(volumes)
            val queue = kit.queue(mapOf(JobKind.Copy to runner), volumes, leftovers = shared)
            queue.cancel(id)
            cleaning.await()

            shared.onMount(sd.volume)
            assertNotNull(memory.bytesOf(temp))

            goOn.complete(Unit)
            kit.waitFor { memory.bytesOf(temp) == null && kit.row(id).tempPath == null }
        }

    @Test
    fun `clear finished keeps a job whose temp file is on a card that is out`() =
        runBlocking<Unit> {
            volumes.unmount(sd.volume)
            val (id, temp) = jobWithTempOnCard(JobStatus.Cancelled)
            val queue = kit.queue(volumes = volumes)

            queue.clearFinished()
            assertEquals(JobStatus.Cancelled, queue.statusOf(id))

            volumes.mount(card, memory)
            leftovers.onMount(sd.volume)
            queue.clearFinished()
            assertNull(queue.statusOf(id))
            assertNull(memory.bytesOf(temp))
        }

    private var made = 0

    private suspend fun jobWithTempOnCard(
        status: JobStatus,
        kind: JobKind = JobKind.Copy,
    ): Pair<JobId, FsPath> {
        val temp = sd.child(".hemisphere-part-${++made}-1").also { memory.putFile(it, DATA) }
        return save(status, temp, kind) to temp
    }

    private suspend fun save(
        status: JobStatus,
        temp: FsPath,
        kind: JobKind = JobKind.Copy,
    ): JobId {
        val request = copy(internal.child("a"), to = sd).copy(kind = kind)
        val row = request.toEntity().copy(status = status.name, tempPath = temp.encode())
        return JobId(kit.database.jobs().insert(row))
    }

    private companion object {
        val DATA = byteArrayOf(1, 2, 3)
        val internal: FsPath = FsPath.root(VolumeId("internal"))
        val sd: FsPath = FsPath.root(VolumeId("sd"))
        val card = Volume(sd.volume, "SD card", Volume.Kind.SdCard)
    }
}
