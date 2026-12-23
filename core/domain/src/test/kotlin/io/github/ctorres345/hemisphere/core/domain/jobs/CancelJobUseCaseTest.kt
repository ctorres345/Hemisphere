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

class CancelJobUseCaseTest {
    private val jobs = FakeJobQueue()

    @Test
    fun `it cancels every job that is not finished`() =
        runTest {
            val ids = JobStatus.entries.associateWith { jobIn(it) }

            ids.values.forEach { CancelJobUseCase(jobs)(it) }

            assertEquals(
                JobStatus.entries.map { if (it.isFinished) it else JobStatus.Cancelled },
                jobs.observe().value.map { it.status },
            )
        }

    private suspend fun jobIn(status: JobStatus): JobId {
        jobs.enqueue(JobRequest(JobKind.Copy, listOf(FsPath.root(VolumeId("sd")).child(status.name))))
        val state = jobs.observe().value.last()
        jobs.setState(state.copy(status = status))
        return state.id
    }
}
