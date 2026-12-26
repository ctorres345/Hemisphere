package io.github.ctorres345.hemisphere.core.jobs.receive

import io.github.ctorres345.hemisphere.core.fs.testing.FakeReceivedFiles
import io.github.ctorres345.hemisphere.core.jobs.CardState
import io.github.ctorres345.hemisphere.core.jobs.JobCursor
import io.github.ctorres345.hemisphere.core.jobs.RoomJobQueue
import io.github.ctorres345.hemisphere.core.jobs.VolumeGuard
import io.github.ctorres345.hemisphere.core.jobs.answer
import io.github.ctorres345.hemisphere.core.jobs.copy.CopySizes
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyTestKit
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyTestKit.Companion.bytes
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyTestKit.Companion.root
import io.github.ctorres345.hemisphere.core.jobs.failure
import io.github.ctorres345.hemisphere.core.jobs.id
import io.github.ctorres345.hemisphere.core.model.ConflictChoice
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobRequest
import io.github.ctorres345.hemisphere.core.model.JobState
import io.github.ctorres345.hemisphere.core.model.JobStatus
import io.github.ctorres345.hemisphere.core.model.ReceivedFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.CountDownLatch

/** Saving files that another app sent, on the walk of a copy (HEM-138). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ReceiveJobRunnerTest {
    private val kit = CopyTestKit()
    private val sent = FakeReceivedFiles()
    private val folder = root.child("Photos")
    private val sizes = CopySizes(CopyTestKit.CHUNK, CopyTestKit.CHECKPOINT)
    private val queue: RoomJobQueue by lazy {
        val runner = ReceiveJobRunner(kit.volumes, kit.jobs.oldFiles(kit.volumes), sent, Dispatchers.IO, sizes)
        kit.jobs.queue(mapOf(JobKind.Receive to runner), volumes = kit.volumes)
    }

    @After
    fun tearDown() = kit.close()

    private fun request(files: List<ReceivedFile>) = checkNotNull(ReceivedSources.request(files, folder))

    private suspend fun save(
        vararg files: ReceivedFile,
        answer: ConflictChoice? = null,
    ): JobState {
        kit.memory.createDirectory(folder)
        val id = queue.enqueue(request(files.toList())).id()
        answer?.let { queue.answer(id, it, applyToAll = true) }
        return withTimeout(CopyTestKit.TIMEOUT_MS) {
            queue.observe().first { list -> list.any { it.id == id && it.status.isFinished } }.first { it.id == id }
        }
    }

    @Test
    fun `one and many files are saved with their names and bytes`() =
        runBlocking<Unit> {
            val one = sent.send("content://a/1", "a.jpg", bytes(37))
            val two = sent.send("content://a/2\nx y", "b ü.txt", bytes(90), size = null)
            val empty = sent.send("content://a/3", "empty", ByteArray(0), size = null)

            assertEquals(JobStatus.Done, save(one).status)
            val job = save(two, empty)

            assertEquals(JobStatus.Done, job.status)
            assertEquals(0, job.itemsFailed)
            assertArrayEquals(bytes(37), kit.memory.bytesOf(folder.child("a.jpg")))
            assertArrayEquals(bytes(90), kit.memory.bytesOf(folder.child("b ü.txt")))
            assertEquals(listOf("a.jpg", "b ü.txt", "empty"), kit.names(folder))
            assertEquals(listOf("Photos"), kit.names(root))
        }

    @Test
    fun `a file that is not as long as its app said is not saved`() =
        runBlocking<Unit> {
            val short = sent.send("content://a/1", "short", bytes(37), size = 38)
            val long = sent.send("content://a/2", "long", bytes(37), size = 36)

            val job = save(short, long)

            assertEquals(JobStatus.Failed, job.status)
            assertEquals(emptyList<String>(), kit.names(folder))
        }

    @Test
    fun `when the other app takes access back the job fails, says so, and leaves nothing`() =
        runBlocking<Unit> {
            val file = sent.send("content://a/1", "a", bytes(37))
            sent.revoked = true

            val job = save(file)

            assertEquals(JobStatus.Failed, job.status)
            assertEquals(FsError.NotLent, job.failure)
            assertEquals(emptyList<String>(), kit.names(folder))
        }

    @Test
    fun `a file that breaks off half way is not saved, the others are`() =
        runBlocking<Unit> {
            val broken = sent.send("content://a/1", "broken", size = 37) { BreaksOff(bytes(20)) }
            val good = sent.send("content://a/2", "good", bytes(5))

            val job = save(broken, good)

            assertEquals(JobStatus.Done, job.status)
            assertEquals(1, job.itemsFailed)
            assertEquals(listOf("good"), kit.names(folder))
        }

    @Test
    fun `a name that is taken is asked about`() =
        runBlocking<Unit> {
            kit.memory.createDirectory(folder)
            kit.memory.putFile(folder.child("a.jpg"), bytes(3))

            val job = save(sent.send("content://a/1", "a.jpg", bytes(9)), answer = ConflictChoice.KeepBoth)

            assertEquals(JobStatus.Done, job.status)
            assertArrayEquals(bytes(3), kit.memory.bytesOf(folder.child("a.jpg")))
            assertArrayEquals(bytes(9), kit.memory.bytesOf(folder.child("a (2).jpg")))
        }

    @Test
    fun `after a restart only the folder is checked, since the files are on no card`() =
        runBlocking<Unit> {
            kit.memory.createDirectory(folder)
            val request = request(listOf(ReceivedFile("content://a/1", "a")))
            val temp = folder.child(".hemisphere-part-1-1")
            kit.memory.putFile(temp, bytes(2))
            val cursor = JobCursor(currentItem = "0", tempPath = temp, sourceSize = 9)

            assertTrue(VolumeGuard(kit.volumes).check(request, cursor, CardState(stayed = false, proven = false)))
        }

    @Test
    fun `a request that cannot be read is no request`() {
        val request = request(listOf(ReceivedFile("content://a/1", "a", 5)))

        assertEquals(ReceivedFile("content://a/1", "a", 5), ReceivedSources.of(request)?.values?.single())
        listOf("", "5", "x content", "- a\n- b").forEach { options ->
            assertNull(options, ReceivedSources.of(JobRequest(JobKind.Receive, request.roots, folder, options)))
        }
    }

    @Test
    fun `a job that the queue could not read back is not made`() {
        assertNull(ReceivedSources.request(listOf(ReceivedFile("content://a/" + "%".repeat(400_000), "a")), folder))
        assertNull(ReceivedSources.request(List(9_000) { ReceivedFile("content://a/$it", "$it".repeat(30)) }, folder))
    }

    @Test
    fun `an app that sends nothing more does not keep the job from being cancelled`() =
        runBlocking<Unit> {
            kit.memory.createDirectory(folder)
            val stuck = Stuck()
            val id = queue.enqueue(request(listOf(sent.send("content://a/1", "a", size = 9) { stuck }))).id()
            withContext(Dispatchers.IO) { stuck.reached.await() }

            queue.cancel(id)

            withTimeout(CopyTestKit.TIMEOUT_MS) {
                queue.observe().first { list -> list.none { it.id == id && !it.status.isFinished } }
                // The temp file goes only once the read has ended.
                while (kit.names(folder).isNotEmpty()) delay(10)
            }
        }

    /** Waits in a read until it is closed, as the pipe of an app that hangs. */
    private class Stuck : InputStream() {
        val reached = CountDownLatch(1)
        private val closed = CountDownLatch(1)

        override fun read(): Int {
            reached.countDown()
            closed.await()
            throw IOException("closed")
        }

        override fun close() = closed.countDown()
    }

    private class BreaksOff(
        bytes: ByteArray,
    ) : InputStream() {
        private val start = ByteArrayInputStream(bytes)

        override fun read(): Int = start.read().also { if (it < 0) throw IOException("the other app died") }
    }
}
