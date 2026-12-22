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

class ResumeJobUseCaseTest {
    private val jobs = FakeJobQueue()

    @Test
    fun `it confirms the card only when the user said it is the same one`() =
        runTest {
            val plain = pausedJob("a")
            val confirmed = pausedJob("b")

            ResumeJobUseCase(jobs)(plain)
            ResumeJobUseCase(jobs)(confirmed, sameCard = true)

            assertEquals(listOf(JobStatus.Queued, JobStatus.Queued), jobs.observe().value.map { it.status })
            assertEquals(listOf(confirmed), jobs.confirmedCards)
        }

    private suspend fun pausedJob(name: String): JobId {
        jobs.enqueue(JobRequest(JobKind.Copy, listOf(FsPath.root(VolumeId("sd")).child(name))))
        val state = jobs.observe().value.last()
        jobs.pause(state.id)
        return state.id
    }
}
