package io.github.ctorres345.hemisphere.core.domain.jobs

import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobRequest
import io.github.ctorres345.hemisphere.core.model.JobStatus
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.testing.FakeJobQueue
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class HasActiveJobsUseCaseTest {
    private val jobs = FakeJobQueue()
    private val hasActiveJobs = HasActiveJobsUseCase(jobs)

    @Test
    fun `a job counts until it is paused or finished`() =
        runTest {
            assertFalse(hasActiveJobs())
            jobs.enqueue(JobRequest(JobKind.Delete, listOf(FsPath.root(VolumeId("sd")).child("a"))))
            val job = jobs.observe().value.single()

            val active =
                JobStatus.entries.filter { status ->
                    hasActiveJobs.also {
                        jobs.setState(
                            job.copy(status = status),
                        )
                    }()
                }

            assertEquals(listOf(JobStatus.Queued, JobStatus.Running, JobStatus.WaitingForConflict), active)
        }
}
