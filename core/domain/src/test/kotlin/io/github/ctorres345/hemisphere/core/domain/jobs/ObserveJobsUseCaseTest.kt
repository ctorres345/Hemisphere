package io.github.ctorres345.hemisphere.core.domain.jobs

import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobProgress
import io.github.ctorres345.hemisphere.core.model.JobRequest
import io.github.ctorres345.hemisphere.core.model.JobState
import io.github.ctorres345.hemisphere.core.model.JobStatus
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.testing.FakeJobQueue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.testTimeSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class ObserveJobsUseCaseTest {
    private val jobs = FakeJobQueue()
    private val seen = mutableListOf<List<ObservedJob>>()

    @Test
    fun `progress many times a second is sampled to 4 updates a second, and the last one arrives`() =
        runTest {
            val job = runningJob()
            observe()

            repeat(200) {
                jobs.setState(job.at(it + 1L))
                delay(10)
            }
            delay(1_000)

            assertTrue("${seen.size} updates in 2 seconds", seen.size in 6..9)
            assertEquals(
                200L,
                last()
                    .state.progress.bytesDone,
            )
        }

    @Test
    fun `nothing is shown until the saved jobs are loaded, however long it takes`() =
        runTest {
            val loading = Job()
            jobs.loading = loading
            observe()
            delay(5.seconds)
            assertEquals(emptyList<List<ObservedJob>>(), seen)

            runningJob()
            loading.complete()
            delay(1_000)

            assertEquals(1, seen.first().size)
        }

    @Test
    fun `a job that ends within one sample is never seen running`() =
        runTest {
            observe()
            val job = runningJob()
            delay(100)
            jobs.setState(job.copy(status = JobStatus.Done))
            delay(1_000)

            assertEquals(
                setOf(JobStatus.Done),
                seen
                    .flatten()
                    .map { it.state.status }
                    .toSet(),
            )
        }

    @Test
    fun `a running job gets a speed and a time left after a second`() =
        runTest {
            val job = runningJob()
            observe()
            delay(500)
            assertNull(last().bytesPerSecond)

            copyAt100BytesPerSecond(job, from = 0, seconds = 4)

            assertEquals(100.0, last().bytesPerSecond!!.toDouble(), 10.0)
            assertEquals(6.0, last().timeLeft!!.inWholeSeconds.toDouble(), 1.0)
        }

    @Test
    fun `a paused job has no speed, and a resumed one starts its speed afresh`() =
        runTest {
            val job = runningJob()
            observe()
            copyAt100BytesPerSecond(job, from = 0, seconds = 4)
            jobs.setState(job.at(400).copy(status = JobStatus.Paused))
            delay(60.seconds)
            assertNull(last().bytesPerSecond)
            assertNull(last().timeLeft)

            copyAt100BytesPerSecond(job, from = 400, seconds = 3)

            assertEquals(100.0, last().bytesPerSecond!!.toDouble(), 10.0)
        }

    @Test
    fun `a file that starts over never gives a negative speed`() =
        runTest {
            val job = runningJob()
            observe()
            copyAt100BytesPerSecond(job, from = 0, seconds = 3)
            copyAt100BytesPerSecond(job, from = 0, seconds = 3)

            assertTrue(seen.flatten().all { (it.bytesPerSecond ?: 1) > 0 })
            assertEquals(100.0, last().bytesPerSecond!!.toDouble(), 10.0)
        }

    @Test
    fun `a paused job says what it needs, and a failed one why`() =
        runTest {
            val job = runningJob()
            observe()
            jobs.setState(job.copy(status = JobStatus.Paused, needsVolumeConfirmation = true))
            delay(1_000)
            assertEquals(JobNeed.CardConfirmation, last().need)

            jobs.setState(job.copy(status = JobStatus.Paused, error = "VolumeUnavailable"))
            delay(1_000)
            assertEquals(JobNeed.Card, last().need)

            jobs.setState(job.copy(status = JobStatus.Paused, error = "NoSpace"))
            delay(1_000)
            assertEquals(JobNeed.Space, last().need)

            jobs.setState(job.copy(status = JobStatus.Paused, error = "PasswordNeeded"))
            delay(1_000)
            assertEquals(JobNeed.Password, last().need)

            jobs.setState(job.copy(status = JobStatus.Paused))
            delay(1_000)
            assertNull(last().need)

            jobs.setState(job.copy(status = JobStatus.Failed, error = "ReadOnly"))
            delay(1_000)
            assertEquals(FsError.ReadOnly, last().failure)
        }

    @Test
    fun `a copy that stalls loses its speed and time left`() =
        runTest {
            val job = runningJob()
            observe()
            copyAt100BytesPerSecond(job, from = 0, seconds = 4)

            delay(10.seconds)

            assertNull(last().bytesPerSecond)
            assertNull(last().timeLeft)
        }

    @Test
    fun `a job that did not change stays the same object while another one runs`() =
        runTest {
            val done = runningJob().copy(status = JobStatus.Done).also(jobs::setState)
            val running = runningJob()
            observe()
            copyAt100BytesPerSecond(running, from = 0, seconds = 2)

            val rows = seen.map { list -> list.single { it.state.id == done.id } }
            assertTrue(rows.size > 2)
            assertTrue(rows.all { it === rows.first() })
        }

    private fun last() = seen.last().single()

    private fun TestScope.observe() {
        backgroundScope.launch { ObserveJobsUseCase(jobs, testTimeSource)().collect { seen += it } }
        runCurrent()
    }

    private suspend fun runningJob(): JobState {
        jobs.enqueue(JobRequest(JobKind.Copy, listOf(FsPath.root(VolumeId("sd")).child("a"))))
        val state =
            jobs
                .observe()
                .value
                .last()
                .copy(status = JobStatus.Running)
        return state.at(0).also(jobs::setState)
    }

    private suspend fun copyAt100BytesPerSecond(
        job: JobState,
        from: Long,
        seconds: Int,
    ) {
        repeat(seconds * 10) {
            jobs.setState(job.at(from + (it + 1) * 10))
            delay(100)
        }
        delay(250)
    }

    private fun JobState.at(bytes: Long) = copy(progress = JobProgress(bytesDone = bytes, bytesTotal = 1_000))
}
