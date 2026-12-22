package io.github.ctorres345.hemisphere.core.domain.jobs

import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobRequest
import io.github.ctorres345.hemisphere.core.model.JobStatus
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.testing.FakeJobQueue
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class ClearFinishedUseCaseTest {
    private val jobs = FakeJobQueue()

    @Test
    fun `it keeps the jobs that are not finished`() =
        runTest {
            JobStatus.entries.forEach { jobIn(it) }

            ClearFinishedUseCase(jobs)()

            assertEquals(
                JobStatus.entries.filterNot { it.isFinished },
                jobs.observe().value.map { it.status },
            )
        }

    private suspend fun jobIn(status: JobStatus) {
        jobs.enqueue(JobRequest(JobKind.Copy, listOf(FsPath.root(VolumeId("sd")).child(status.name))))
        val state = jobs.observe().value.last()
        jobs.setState(state.copy(status = status))
    }
}
