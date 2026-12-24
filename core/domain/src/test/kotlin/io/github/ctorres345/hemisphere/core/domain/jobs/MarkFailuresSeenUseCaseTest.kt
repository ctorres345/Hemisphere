package io.github.ctorres345.hemisphere.core.domain.jobs

import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobRequest
import io.github.ctorres345.hemisphere.core.model.JobStatus
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.testing.FakeJobQueue
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkFailuresSeenUseCaseTest {
    private val jobs = FakeJobQueue()

    @Test
    fun `only the failed jobs it is given count as seen`() =
        runTest {
            JobStatus.entries.forEach { jobIn(it) }
            jobIn(JobStatus.Failed)
            val given =
                jobs
                    .observe()
                    .value
                    .dropLast(1)
                    .mapTo(mutableSetOf()) { it.id }

            MarkFailuresSeenUseCase(jobs)(given)

            val seen = jobs.observe().value.filter { it.failureSeen }
            assertEquals(listOf(JobStatus.Failed), seen.map { it.status })
            assertTrue(seen.single().id in given)
        }

    private suspend fun jobIn(status: JobStatus) {
        jobs.enqueue(JobRequest(JobKind.Copy, listOf(FsPath.root(VolumeId("sd")).child(status.name))))
        val state = jobs.observe().value.last()
        jobs.setState(state.copy(status = status))
    }
}
