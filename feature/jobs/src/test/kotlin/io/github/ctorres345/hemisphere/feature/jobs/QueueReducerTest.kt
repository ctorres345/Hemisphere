package io.github.ctorres345.hemisphere.feature.jobs

import io.github.ctorres345.hemisphere.core.domain.jobs.ObservedJob
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobProgress
import io.github.ctorres345.hemisphere.core.model.JobStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/** The reducer alone: pure state in, state out. */
class QueueReducerTest {
    @Test
    fun `active jobs keep the queue's order and finished ones show the newest first`() {
        val state =
            with(JobSamples) { state(running, done, paused, failed, waiting, cancelled, queued) }

        assertEquals(with(JobSamples) { listOf(running, paused, waiting, queued) }, state.active)
        assertEquals(with(JobSamples) { listOf(cancelled, failed, done) }, state.finished)
    }

    @Test
    fun `the chip shows for a queued, running, paused or waiting job only`() {
        JobStatus.entries.forEach { status ->
            val chip = JobSamples.state(ObservedJob(JobSamples.job(1, JobKind.Copy, status))).chip

            assertEquals(status.name, if (status.isFinished) null else ChipState(jobs = 1, percent = null), chip)
        }
        assertEquals(ChipState(jobs = 1, percent = 10, waiting = true), JobSamples.state(JobSamples.waiting).chip)
        assertNull(JobSamples.state().chip)
    }

    @Test
    fun `the chip's percent weighs jobs by bytes and leaves out one that is not counted yet`() {
        val big = ObservedJob(JobSamples.job(1, JobKind.Copy, JobStatus.Running, bytes = JobSamples.bytes(100, 900)))
        val small = ObservedJob(JobSamples.job(2, JobKind.Copy, JobStatus.Paused, bytes = JobSamples.bytes(100, 100)))
        val uncounted = ObservedJob(JobSamples.job(3, JobKind.Move, JobStatus.Queued))

        assertEquals(ChipState(jobs = 3, percent = 20), JobSamples.state(big, small, uncounted).chip)
    }

    @Test
    fun `jobs without bytes count items`() {
        val deleting = JobSamples.job(1, JobKind.Delete, JobStatus.Running)
        val progress = JobProgress(itemsDone = 1, itemsTotal = 4)

        assertEquals(25, JobSamples.state(ObservedJob(deleting.copy(progress = progress))).chip?.percent)
    }

    @Test
    fun `the sheet stays open while jobs change, until it is closed`() {
        val open = reduce(QueueUiState(), QueueResult.SheetOpened)
        val updated = reduce(open, QueueResult.JobsLoaded(listOf(JobSamples.done)))

        assertEquals(
            listOf(true, true, false),
            listOf(open, updated, reduce(updated, QueueResult.SheetClosed)).map {
                it.sheetOpen
            },
        )
    }

    @Test
    fun `a change that failed after the sheet closed is not said when it opens again`() {
        val late = reduce(QueueUiState(), QueueResult.ChangeEnded(saved = false))

        assertFalse(reduce(late, QueueResult.SheetOpened).changeFailed)
    }

    @Test
    fun `a job is announced when it starts, needs the user and ends, not as it progresses or is cancelled`() {
        val running = JobSamples.running
        val further = running.copy(state = running.state.copy(progress = JobSamples.bytes(600, 1_202)))
        val asks = further.withStatus(JobStatus.WaitingForConflict)
        val done = further.withStatus(JobStatus.Done)

        val steps = listOf(running, further, asks, further, asks, done).map { listOf(it) }

        assertEquals(listOf(running, running, asks, null, asks, done), announcedAfterEach(steps))
        val cancelled = running.withStatus(JobStatus.Cancelled)
        assertEquals(listOf(running, null), announcedAfterEach(listOf(listOf(running), listOf(cancelled))))
    }

    @Test
    fun `the jobs of an earlier run are not announced, and one that fails at once is`() {
        val old = with(JobSamples) { state(done, paused, needsCard) }
        assertNull(old.announced)

        val more = with(JobSamples) { listOf(done, paused, needsCard, failed) }
        assertEquals(JobSamples.failed, reduce(old, QueueResult.JobsLoaded(more)).announced)
    }

    @Test
    fun `a failure is announced over a job that starts at the same time`() {
        val failed = JobSamples.running.withStatus(JobStatus.Failed)
        val steps = listOf(listOf(JobSamples.running), listOf(failed, JobSamples.queued))

        assertEquals(listOf(JobSamples.running, failed), announcedAfterEach(steps))
    }

    @Test
    fun `clearing a job takes back its announcement`() {
        val done = JobSamples.running.withStatus(JobStatus.Done)

        val steps = listOf(listOf(JobSamples.running), listOf(done), emptyList())

        assertEquals(listOf(JobSamples.running, done, null), announcedAfterEach(steps))
    }

    private fun ObservedJob.withStatus(status: JobStatus) = copy(state = state.copy(status = status))

    private fun announcedAfterEach(steps: List<List<ObservedJob>>): List<ObservedJob?> =
        steps
            .runningFold(JobSamples.state()) { state, jobs -> reduce(state, QueueResult.JobsLoaded(jobs)) }
            .drop(1)
            .map { it.announced }
}
