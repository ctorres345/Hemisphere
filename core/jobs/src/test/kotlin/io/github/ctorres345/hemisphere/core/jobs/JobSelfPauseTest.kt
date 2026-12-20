package io.github.ctorres345.hemisphere.core.jobs

import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobStatus
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A runner that pauses its own job leaves it Paused with its reason, until the user acts (HEM-45). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class JobSelfPauseTest {
    private val kit = JobsTestKit()
    private val request = copy(path("v", "a"), to = path("v", "dst"))

    @After
    fun tearDown() = kit.close()

    @Test
    fun `a job that pauses itself shows why, survives a restart and can be resumed`() =
        runBlocking<Unit> {
            var full = true
            val runner = JobRunner { if (full) throw JobPausedException("NoSpace") }
            val queue = kit.queue(mapOf(JobKind.Copy to runner))
            val id = queue.enqueue(request).id()
            queue.awaitStatus(id, JobStatus.Paused)
            assertEquals("NoSpace", queue.onlyJob().error)

            val restarted = kit.queue(mapOf(JobKind.Copy to runner))
            restarted.awaitStatus(id, JobStatus.Paused)
            assertEquals("NoSpace", restarted.onlyJob().error)

            full = false
            restarted.resume(id)
            restarted.awaitStatus(id, JobStatus.Done)
            assertNull(restarted.onlyJob().error)
        }

    @Test
    fun `a cancel asked for while the job pauses itself wins`() =
        runBlocking<Unit> {
            val started = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val runner =
                JobRunner {
                    started.complete(Unit)
                    withContext(NonCancellable) { release.await() }
                    throw JobPausedException("NoSpace")
                }
            val queue = kit.queue(mapOf(JobKind.Copy to runner))
            val id = queue.enqueue(request).id()
            started.await()

            queue.cancel(id)
            release.complete(Unit)

            queue.awaitStatus(id, JobStatus.Cancelled)
            assertNull(queue.onlyJob().error)
        }
}
