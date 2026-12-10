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

            // As after process death: the failed copy is not run again.
            val restarted = kit.queue()
            restarted.awaitStatus(id, JobStatus.Failed)
            assertTrue(kit.runner.noStart())
        }

    @Test
    fun aFailedFlushStillWritesTheStatus() =
        runBlocking<Unit> {
            val runner =
                JobRunner { job ->
                    job.progress(JobProgress(bytesDone = 1), null)
                    // Within the save interval, so only the flush would save it.
                    job.progress(JobProgress(bytesDone = 2), null)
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
            queue.awaitStatus(first, JobStatus.Failed)
            val tries = kit.dao.statusWrites.get()

            delay(QUIET_MS)
            assertEquals(tries, kit.dao.statusWrites.get())

            // One retry of the kept status, which fails and ends the pass, then the new job's start.
            val second = queue.enqueue(delete(path("sd", "b"))).id()
            queue.awaitStatus(second, JobStatus.Failed)
            assertEquals(tries + 2, kit.dao.statusWrites.get())
        }

    private companion object {
        const val QUIET_MS = 300L
    }
}
