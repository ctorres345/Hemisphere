package io.github.ctorres345.hemisphere.core.domain.jobs

import io.github.ctorres345.hemisphere.core.model.EnqueueResult
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.JobId
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobRequest
import io.github.ctorres345.hemisphere.core.model.JobStatus
import io.github.ctorres345.hemisphere.core.model.UndoableJob
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.testing.FakeJobQueue
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant

class UndoLastUseCaseTest {
    private val jobs = FakeJobQueue()
    private val finished: Instant = Instant.parse("2026-12-22T10:00:00Z")
    private var now = finished
    private val undoLast = UndoLastUseCase(jobs) { now }

    @Test
    fun `the last job is undone within ten minutes`() =
        runTest {
            jobs.lastUndoable = UndoableJob(JobId(7), finished)
            now = finished + Duration.ofMinutes(10) - Duration.ofMillis(1)

            assertTrue(undoLast(JobId(7)) is UndoLastResult.Queued)
            assertEquals(JobKind.Undo, jobs.enqueued.single().kind)
        }

    @Test
    fun `Undo expires after ten minutes, and when the clock was set back`() =
        runTest {
            jobs.lastUndoable = UndoableJob(JobId(7), finished)

            for (at in listOf(finished + Duration.ofMinutes(10), finished - Duration.ofSeconds(1))) {
                now = at
                assertEquals(UndoLastResult.NotOffered, undoLast(JobId(7)))
            }
            assertEquals(emptyList<JobRequest>(), jobs.enqueued)
        }

    @Test
    fun `Undo expires when the next undoable job finished`() =
        runTest {
            jobs.lastUndoable = UndoableJob(JobId(8), finished)

            assertEquals(UndoLastResult.NotOffered, undoLast(JobId(7)))
            assertEquals(emptyList<JobRequest>(), jobs.enqueued)
        }

    @Test
    fun `a double tap queues one undo`() =
        runTest {
            jobs.lastUndoable = UndoableJob(JobId(7), finished)

            assertTrue(undoLast(JobId(7)) is UndoLastResult.Queued)
            assertEquals(UndoLastResult.NotOffered, undoLast(JobId(7)))
            assertEquals(1, jobs.enqueued.size)
        }

    @Test
    fun `an undo refused because its paths are in use can be tried again`() =
        runTest {
            jobs.lastUndoable = UndoableJob(JobId(7), finished)
            jobs.refuseNext = true

            assertEquals(UndoLastResult.InUse, undoLast(JobId(7)))
            assertTrue(undoLast(JobId(7)) is UndoLastResult.Queued)
        }

    @Test
    fun `a job that still runs is cancelled and undone, but a copy is left alone`() =
        runTest {
            val root = FsPath.root(VolumeId("sd"))
            val move = enqueued(JobRequest(JobKind.Move, listOf(root.child("a")), root.child("dst")))
            val copy = enqueued(JobRequest(JobKind.Copy, listOf(root.child("b")), root.child("dst")))

            assertTrue(undoLast(move) is UndoLastResult.Queued)
            assertEquals(UndoLastResult.NotOffered, undoLast(copy))

            val states = jobs.observe().value.associate { it.id to it.status }
            assertEquals(JobStatus.Cancelled to JobStatus.Queued, states[move] to states[copy])
        }

    private suspend fun enqueued(request: JobRequest): JobId = (jobs.enqueue(request) as EnqueueResult.Accepted).id
}
