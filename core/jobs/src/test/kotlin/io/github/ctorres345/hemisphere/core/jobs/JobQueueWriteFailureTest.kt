package io.github.ctorres345.hemisphere.core.jobs

import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobProgress
import io.github.ctorres345.hemisphere.core.model.JobStatus
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A status write that fails (a full disk) is shown at once and written on the next change (HEM-78). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class JobQueueWriteFailureTest {
    private val kit = JobsTestKit()

    @After
    fun tearDown() = kit.close()

    @Test
    fun aFinishedJobWhoseWriteFailedIsSavedOnTheNextChange() =
        runBlocking<Unit> {
            val queue = kit.queue()
            val id = queue.enqueue(delete(path("sd", "a"))).id()
            assertEquals(id, kit.runner.awaitStart())

            kit.dao.failStatus = true
            kit.runner.release(id)
            queue.awaitStatus(id, JobStatus.Done)
            assertEquals(JobStatus.Running.name, kit.row(id).status)

            kit.dao.failStatus = false
            queue.enqueue(delete(path("sd", "b"))).id()
            assertEquals(JobStatus.Done.name, kit.row(id).status)
        }

    @Test
    fun aJobThatFailedToStartIsSavedFailedAndNeverRunsAgain() =
        runBlocking<Unit> {
            val queue = kit.queue()
            kit.dao.failStatus = true
            val id = queue.enqueue(delete(path("sd", "a"))).id()
            queue.awaitStatus(id, JobStatus.Failed)
            assertEquals(JobStatus.Queued.name, kit.row(id).status)

            kit.dao.failStatus = false
            val next = queue.enqueue(delete(path("sd", "b"))).id()
            assertEquals(JobStatus.Failed.name, kit.row(id).status)
            assertEquals(next, kit.runner.awaitStart())

            val afterProcessDeath = kit.queue()
            afterProcessDeath.awaitStatus(id, JobStatus.Failed)
            assertTrue(kit.runner.noStart())
        }

    @Test
    fun aFailedFlushStillWritesTheStatus() =
        runBlocking<Unit> {
            val runner =
                JobRunner { job ->
                    val savedAtOnce = JobProgress(bytesDone = 1)
                    val unsavedWithinInterval = JobProgress(bytesDone = 2)
                    job.progress(savedAtOnce, null)
                    job.progress(unsavedWithinInterval, null)
                    kit.dao.failProgress = true
                }
            val queue = kit.queue(mapOf(JobKind.Delete to runner))
            val id = queue.enqueue(delete(path("sd", "a"))).id()
            queue.awaitStatus(id, JobStatus.Done)
            assertEquals(JobStatus.Done.name, kit.row(id).status)
            assertEquals(1L, kit.row(id).bytesDone)
        }

    /** A disk that stays full costs one try per change, never a loop. */
    @Test
    fun aFullDiskIsTriedOncePerChange() =
        runBlocking<Unit> {
            val queue = kit.queue()
            kit.dao.failStatus = true
            val first = queue.enqueue(delete(path("sd", "a"))).id()
            val second = queue.enqueue(delete(path("sd", "b"))).id()
            queue.awaitStatus(first, JobStatus.Failed)
            queue.awaitStatus(second, JobStatus.Failed)
            val tries = kit.dao.statusWrites.get()

            delay(QUIET_MS)
            assertEquals(tries, kit.dao.statusWrites.get())

            val third = queue.enqueue(delete(path("sd", "c"))).id()
            queue.awaitStatus(third, JobStatus.Failed)
            val firstKeptRetryEndsThePass = 1
            val thirdStart = 1
            assertEquals(tries + firstKeptRetryEndsThePass + thirdStart, kit.dao.statusWrites.get())
        }

    private companion object {
        const val QUIET_MS = 1_000L
    }
}
