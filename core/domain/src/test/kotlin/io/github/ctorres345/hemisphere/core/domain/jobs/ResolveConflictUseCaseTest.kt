package io.github.ctorres345.hemisphere.core.domain.jobs

import io.github.ctorres345.hemisphere.core.model.ConflictChoice
import io.github.ctorres345.hemisphere.core.model.ConflictDetails
import io.github.ctorres345.hemisphere.core.model.ConflictId
import io.github.ctorres345.hemisphere.core.model.ConflictSide
import io.github.ctorres345.hemisphere.core.model.EnqueueResult
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.JobConflict
import io.github.ctorres345.hemisphere.core.model.JobId
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobRequest
import io.github.ctorres345.hemisphere.core.model.JobStatus
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.testing.FakeJobQueue
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ResolveConflictUseCaseTest {
    private val jobs = FakeJobQueue()
    private val resolveConflict = ResolveConflictUseCase(jobs)
    private val root = FsPath.root(VolumeId("sd"))

    @Test
    fun `an answer lets the job go on, with apply to all passed along`() =
        runTest {
            val id = waitingJob(canReplace = true)

            assertTrue(resolveConflict(id, ConflictId(7), ConflictChoice.Replace, applyToAll = true))

            assertEquals(listOf(FakeJobQueue.Answer(id, ConflictId(7), ConflictChoice.Replace, true)), jobs.answers)
            val state = jobs.observe().value.single()
            assertEquals(JobStatus.Running to null, state.status to state.conflict)
        }

    @Test
    fun `a second tap, or an answer the conflict does not offer, changes nothing`() =
        runTest {
            val id = waitingJob(canReplace = false)

            assertFalse(resolveConflict(id, ConflictId(6), ConflictChoice.Skip))
            assertFalse(resolveConflict(id, ConflictId(7), ConflictChoice.Replace))
            assertEquals(
                JobStatus.WaitingForConflict,
                jobs
                    .observe()
                    .value
                    .single()
                    .status,
            )

            assertTrue(resolveConflict(id, ConflictId(7), ConflictChoice.Skip))
            assertFalse(resolveConflict(id, ConflictId(7), ConflictChoice.Skip))
        }

    private suspend fun waitingJob(canReplace: Boolean): JobId {
        val file = root.child("a.txt")
        val request = JobRequest(JobKind.Copy, listOf(file), root.child("dst"))
        val id = (jobs.enqueue(request) as EnqueueResult.Accepted).id
        val side = ConflictSide(Entry.Kind.File, size = 1)
        val details = ConflictDetails(file, root.child("dst").child("a.txt"), side, side, canReplace)
        val state = jobs.observe().value.single()
        jobs.setState(
            state.copy(status = JobStatus.WaitingForConflict, conflict = JobConflict(ConflictId(7), details)),
        )
        return id
    }
}
