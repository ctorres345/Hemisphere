package io.github.ctorres345.hemisphere.core.jobs

import io.github.ctorres345.hemisphere.core.model.JobStatus
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.coroutines.CoroutineContext

/** A queue rebuilt from a saved `state.db`, as after process death (HEM-43). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class JobQueueRestartTest {
    private val kit = JobsTestKit()

    @After
    fun tearDown() = kit.close()

    @Test
    fun aRunningJobComesBackPausedAndDoesNotRun() =
        runBlocking<Unit> {
            val id = kit.saved(copy(path("int", "a.iso"), to = path("sd", "ROMs")), JobStatus.Running)
            val queue = kit.queue()
            queue.awaitStatus(id, JobStatus.Paused)
            assertEquals(JobStatus.Paused.name, kit.row(id).status)
            assertTrue(kit.runner.noStart())
            assertEquals(JobStatus.Paused, queue.statusOf(id))
        }

    @Test
    fun savedJobsAreShownOnceAwaited() =
        runBlocking<Unit> {
            val id = kit.saved(delete(path("sd", "a")), JobStatus.Done)
            val queue = kit.queue()

            queue.awaitSavedJobs()

            assertEquals(listOf(id), queue.observe().value.map { it.id })
        }

    @Test
    fun aPausedJobRunsAgainOnlyWhenResumed() =
        runBlocking<Unit> {
            val id = kit.saved(delete(path("sd", "ROMs")), JobStatus.Running)
            val queue = kit.queue()
            queue.awaitStatus(id, JobStatus.Paused)
            queue.resume(id)
            assertEquals(id, kit.runner.awaitStart())
            queue.awaitStatus(id, JobStatus.Running)
        }

    /** A waiting job lost its runner with the process, so it waits for Resume, which asks again. */
    @Test
    fun aFinishedJobKeepsItsStatusAndAWaitingOneIsPaused() =
        runBlocking<Unit> {
            val done = kit.saved(delete(path("sd", "a")), JobStatus.Done)
            val waiting = kit.saved(delete(path("sd", "b")), JobStatus.WaitingForConflict)
            val queue = kit.queue()
            queue.awaitStatus(done, JobStatus.Done)
            assertEquals(JobStatus.Paused, queue.statusOf(waiting))
            assertEquals(JobStatus.Paused.name, kit.row(waiting).status)
        }

    /** A queued job never started, so it is scheduled again; that is not a silent resume. */
    @Test
    fun aQueuedJobIsScheduledAgain() =
        runBlocking<Unit> {
            val id = kit.saved(delete(path("sd", "a")), JobStatus.Queued)
            kit.queue()
            assertEquals(id, kit.runner.awaitStart())
        }

    /** The app's thread can be held up while it makes the queue, and a restored job can end by then. */
    @Test
    fun aSavedJobThatEndsWhileTheQueueIsStillBeingMadeIsDone() =
        runBlocking<Unit> {
            val id = kit.saved(delete(path("sd", "a")), JobStatus.Queued)
            kit.runner.release(id)

            val queue = kit.queue(context = HeldUpCaller(Thread.currentThread()))

            queue.awaitStatus(id, JobStatus.Done)
        }

    @Test
    fun aDamagedRowFailsInsteadOfCrashing() =
        runBlocking<Unit> {
            val id = kit.saved(delete(path("sd", "a")), JobStatus.Paused)
            kit.database.openHelper.writableDatabase
                .execSQL("UPDATE jobs SET roots = 'junk' WHERE id = ${id.value}")
            val queue = kit.queue()
            queue.awaitStatus(id, JobStatus.Failed)
            assertEquals(JobStatus.Failed.name, kit.row(id).status)
        }

    /** A job left waiting on a conflict has no runner after a restart, but can still be cancelled. */
    @Test
    fun aJobLeftWaitingOnAConflictCanBeCancelled() =
        runBlocking<Unit> {
            val id = kit.saved(delete(path("sd", "b")), JobStatus.WaitingForConflict)
            val queue = kit.queue()
            queue.awaitStatus(id, JobStatus.Paused)
            queue.cancel(id)
            queue.awaitStatus(id, JobStatus.Cancelled)
            queue.enqueue(delete(path("sd", "b"))).id()
        }
}

/** Runs work on [Dispatchers.IO], and holds up [caller] after the first work it starts, so that work gets ahead. */
private class HeldUpCaller(
    private val caller: Thread,
) : CoroutineDispatcher() {
    private var held = false

    override fun dispatch(
        context: CoroutineContext,
        block: Runnable,
    ) {
        Dispatchers.IO.dispatch(context, block)
        if (Thread.currentThread() === caller && !held) {
            held = true
            Thread.sleep(HOLD_MS)
        }
    }

    private companion object {
        const val HOLD_MS = 500L
    }
}
