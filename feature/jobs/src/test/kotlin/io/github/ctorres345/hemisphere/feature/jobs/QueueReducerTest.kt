package io.github.ctorres345.hemisphere.feature.jobs

import io.github.ctorres345.hemisphere.core.domain.jobs.ObservedJob
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.JobId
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
    fun `the chip shows for a queued, running, paused or waiting job, and for one that failed`() {
        JobStatus.entries.forEach { status ->
            val chip = JobSamples.state(ObservedJob(JobSamples.job(1, JobKind.Copy, status))).chip

            val expected =
                when (status) {
                    JobStatus.Failed -> ChipState(jobs = 0, percent = null, failed = 1)
                    JobStatus.Done, JobStatus.Cancelled -> null
                    else -> ChipState(jobs = 1, percent = null, running = status == JobStatus.Running)
                }
            assertEquals(status.name, expected, chip)
        }
        assertEquals(ChipState(jobs = 1, percent = 10, waiting = true), JobSamples.state(JobSamples.waiting).chip)
        assertNull(JobSamples.state().chip)
    }

    @Test
    fun `the chip's percent weighs jobs by bytes and leaves out one that is not counted yet`() {
        val big = ObservedJob(JobSamples.job(1, JobKind.Copy, JobStatus.Running, bytes = JobSamples.bytes(100, 900)))
        val small = ObservedJob(JobSamples.job(2, JobKind.Copy, JobStatus.Paused, bytes = JobSamples.bytes(100, 100)))
        val uncounted = ObservedJob(JobSamples.job(3, JobKind.Move, JobStatus.Queued))

        assertEquals(ChipState(jobs = 3, percent = 20, running = true), JobSamples.state(big, small, uncounted).chip)
    }

    @Test
    fun `a copy that failed stays on the chip until the sheet was opened and closed`() {
        val copying = JobSamples.state(JobSamples.running).copy(sheetOpen = false)
        val failed = reduce(copying, QueueResult.JobsLoaded(listOf(JobSamples.failedCopy)))
        val said = ChipState(jobs = 0, percent = null, failed = 1, failure = FsError.NoSpace)
        assertEquals(said, failed.chip)

        val open = reduce(failed, QueueResult.SheetOpened)
        assertEquals(said, open.chip)

        val closed = reduce(open, QueueResult.SheetClosed)
        assertNull(closed.chip)
        assertEquals(listOf(JobSamples.failedCopy.state.id), closed.finished.map { it.state.id })
    }

    @Test
    fun `a list read before the seen failure was saved does not bring it back, and a new failure shows`() {
        val old = listOf(JobSamples.running, JobSamples.failedCopy)
        val closed = reduce(JobSamples.state(*old.toTypedArray()), QueueResult.SheetClosed)

        val stale = reduce(closed, QueueResult.JobsLoaded(old))
        assertEquals(ChipState(jobs = 1, percent = 46, running = true), stale.chip)

        assertEquals(1, reduce(stale, QueueResult.JobsLoaded(old + JobSamples.partlyFailed)).chip?.failed)
    }

    @Test
    fun `the failures of an earlier run show on the chip, except the ones already seen`() {
        val seen = JobSamples.failed.copy(state = JobSamples.failed.state.copy(failureSeen = true))

        assertEquals(1, JobSamples.state(seen, JobSamples.failedCopy).chip?.failed)
        assertNull(JobSamples.state(seen).chip)
    }

    @Test
    fun `failures count next to the active jobs, and have a reason only when they share it`() {
        val sameReason = JobSamples.failedCopy.copy(state = JobSamples.failedCopy.state.copy(id = JobId(11)))
        val same = with(JobSamples) { state(running, failedCopy, sameReason) }.chip
        assertEquals(ChipState(jobs = 1, percent = 46, running = true, failed = 2, failure = FsError.NoSpace), same)

        val mixed = with(JobSamples) { state(failed, failedCopy) }.chip
        assertEquals(ChipState(jobs = 0, percent = null, failed = 2), mixed)
    }

    @Test
    fun `a copy that left files out is a failure on the chip and for TalkBack`() {
        val copying = JobSamples.partlyFailed.withStatus(JobStatus.Running)
        val ended = reduce(JobSamples.state(copying), QueueResult.JobsLoaded(listOf(JobSamples.partlyFailed)))
        val said = ChipState(jobs = 0, percent = null, failed = 1, failure = FsError.AccessDenied)

        assertEquals(said, ended.chip)
        assertEquals(JobSamples.partlyFailed, ended.announced)
        assertNull(reduce(ended, QueueResult.SheetClosed).chip)
    }

    @Test
    fun `originals that moves left behind are counted on the chip until the sheet was closed`() {
        val other = JobSamples.keptOriginals.copy(state = JobSamples.keptOriginals.state.copy(id = JobId(14)))
        val ended = with(JobSamples) { state(keptOriginals, other) }
        val said = ChipState(0, percent = null, failed = 2, originalsKept = 6, failure = FsError.ReadOnly)

        assertEquals(said, ended.chip)
        assertNull(reduce(ended, QueueResult.SheetClosed).chip)
    }

    @Test
    fun `originals left behind next to a real failure are one more failed job on the chip`() {
        val mixed = with(JobSamples) { state(keptOriginals, failedCopy) }.chip

        assertEquals(ChipState(jobs = 0, percent = null, failed = 2), mixed)
    }

    @Test
    fun `clearing takes the failure off the chip`() {
        val failed = JobSamples.state(JobSamples.failedCopy)

        assertNull(reduce(failed, QueueResult.JobsLoaded(emptyList())).chip)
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
