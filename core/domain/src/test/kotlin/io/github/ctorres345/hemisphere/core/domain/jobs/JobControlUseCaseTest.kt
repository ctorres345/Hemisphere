package io.github.ctorres345.hemisphere.core.domain.jobs

import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.JobId
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobRequest
import io.github.ctorres345.hemisphere.core.model.JobStatus
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.testing.FakeJobQueue
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** Each queue control reaches the job it names and no other. */
class JobControlUseCaseTest {
    private val jobs = FakeJobQueue()

    @Test
    fun `pause, resume, cancel and clear each change only the job they name`() =
        runTest {
            val first = enqueue("a")
            val second = enqueue("b")

            PauseJobUseCase(jobs)(first)
            assertEquals(mapOf(first to JobStatus.Paused, second to JobStatus.Queued), statuses())

            ResumeJobUseCase(jobs)(first)
            assertEquals(mapOf(first to JobStatus.Queued, second to JobStatus.Queued), statuses())

            CancelJobUseCase(jobs)(second)
            assertEquals(mapOf(first to JobStatus.Queued, second to JobStatus.Cancelled), statuses())

            ClearFinishedUseCase(jobs)()
            assertEquals(mapOf(first to JobStatus.Queued), statuses())
        }

    private suspend fun enqueue(name: String): JobId {
        jobs.enqueue(JobRequest(JobKind.Copy, listOf(FsPath.root(VolumeId("sd")).child(name))))
        return jobs
            .observe()
            .value
            .last()
            .id
    }

    private fun statuses() = jobs.observe().value.associate { it.id to it.status }
}
