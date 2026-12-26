package io.github.ctorres345.hemisphere.feature.jobs

import android.database.sqlite.SQLiteFullException
import io.github.ctorres345.hemisphere.core.domain.jobs.CancelJobUseCase
import io.github.ctorres345.hemisphere.core.domain.jobs.ClearFinishedUseCase
import io.github.ctorres345.hemisphere.core.domain.jobs.MarkFailuresSeenUseCase
import io.github.ctorres345.hemisphere.core.domain.jobs.ObserveJobsUseCase
import io.github.ctorres345.hemisphere.core.domain.jobs.ObservedJob
import io.github.ctorres345.hemisphere.core.domain.jobs.PauseJobUseCase
import io.github.ctorres345.hemisphere.core.domain.jobs.ResolveConflictUseCase
import io.github.ctorres345.hemisphere.core.domain.jobs.ResumeJobUseCase
import io.github.ctorres345.hemisphere.core.domain.jobs.UnlockJobUseCase
import io.github.ctorres345.hemisphere.core.fs.testing.FakeVolumeRepository
import io.github.ctorres345.hemisphere.core.fs.testing.InMemoryProvider
import io.github.ctorres345.hemisphere.core.jobs.JobQueue
import io.github.ctorres345.hemisphere.core.model.ArchivePassword
import io.github.ctorres345.hemisphere.core.model.ConflictChoice
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.JobId
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobRequest
import io.github.ctorres345.hemisphere.core.model.JobStatus
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.testing.FakeJobQueue
import io.github.ctorres345.hemisphere.core.testing.MainDispatcherRule
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Real use cases over a fake queue: each intent reaches the queue and its result is shown. No mocks. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class QueueViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val queue = FakeJobQueue()
    private val storage = InMemoryProvider()
    private val volumes = FakeVolumeRepository(storage)

    @Test
    fun `pause, resume, cancel and clear change the job and the list`() =
        runTest(main.dispatcher) {
            val id = enqueue()
            val viewModel = viewModel()
            delay(LONGER_THAN_ONE_SAMPLE)

            viewModel.onIntent(QueueIntent.Pause(id))
            delay(LONGER_THAN_ONE_SAMPLE)
            assertEquals(listOf(JobStatus.Paused), viewModel.activeStatuses())

            viewModel.onIntent(QueueIntent.Resume(id))
            delay(LONGER_THAN_ONE_SAMPLE)
            assertEquals(listOf(JobStatus.Queued), viewModel.activeStatuses())
            assertEquals(emptyList<JobId>(), queue.confirmedCards)

            viewModel.onIntent(QueueIntent.Cancel(id))
            delay(LONGER_THAN_ONE_SAMPLE)
            assertEquals(emptyList<JobStatus>(), viewModel.activeStatuses())
            assertEquals(1, viewModel.state.value.finished.size)

            viewModel.onIntent(QueueIntent.ClearFinished)
            delay(LONGER_THAN_ONE_SAMPLE)
            assertEquals(emptyList<ObservedJob>(), viewModel.state.value.finished)
        }

    @Test
    fun `confirming the card resumes the job as on the same card`() =
        runTest(main.dispatcher) {
            val id = enqueue()
            queue.pause(id)

            viewModel().onIntent(QueueIntent.ConfirmCard(id))

            assertEquals(listOf(id), queue.confirmedCards)
        }

    @Test
    fun `the chip opens the sheet and Close closes it`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()

            viewModel.onIntent(QueueIntent.Open)
            assertTrue(viewModel.state.value.sheetOpen)

            viewModel.onIntent(QueueIntent.Close)
            assertFalse(viewModel.state.value.sheetOpen)
        }

    @Test
    fun `closing the sheet saves that its failures were seen, for the next start of the app too`() =
        runTest(main.dispatcher) {
            val id = enqueueFailed()
            val viewModel = viewModel()
            delay(LONGER_THAN_ONE_SAMPLE)
            assertEquals(1, viewModel.failedOnChip())

            viewModel.onIntent(QueueIntent.Open)
            delay(LONGER_THAN_ONE_SAMPLE)
            assertEquals(1, viewModel.failedOnChip())
            assertEquals(1, chipAfterRestart()?.failed)

            viewModel.onIntent(QueueIntent.Close)
            assertNull(viewModel.state.value.chip)
            delay(LONGER_THAN_ONE_SAMPLE)
            assertNull(viewModel.state.value.chip)
            assertNull(chipAfterRestart())
            assertEquals(
                listOf(id),
                viewModel.state.value.finished
                    .map { it.state.id },
            )
        }

    @Test
    fun `a failure that cannot be saved as seen still closes the sheet`() =
        runTest(main.dispatcher) {
            enqueueFailed()
            val full =
                object : JobQueue by queue {
                    override suspend fun markFailuresSeen(ids: Set<JobId>) = throw SQLiteFullException()
                }
            val viewModel = viewModel(full)
            delay(LONGER_THAN_ONE_SAMPLE)
            viewModel.onIntent(QueueIntent.Open)

            viewModel.onIntent(QueueIntent.Close)

            assertFalse(viewModel.state.value.sheetOpen)
            assertNull(viewModel.state.value.chip)
            assertFalse(viewModel.state.value.changeFailed)
        }

    @Test
    fun `a change that cannot be saved is said, until one is saved`() =
        runTest(main.dispatcher) {
            val id = enqueue()
            val full =
                object : JobQueue by queue {
                    override suspend fun pause(id: JobId) = throw SQLiteFullException()
                }
            val viewModel = viewModel(full)

            viewModel.onIntent(QueueIntent.Pause(id))
            assertTrue(viewModel.state.value.changeFailed)

            viewModel.onIntent(QueueIntent.Cancel(id))
            assertFalse(viewModel.state.value.changeFailed)
        }

    @Test
    fun `an answer reaches the queue with its job, conflict and for all, and the job goes on`() =
        runTest(main.dispatcher) {
            val id = enqueueWaiting()
            val viewModel = viewModel()
            viewModel.onIntent(QueueIntent.ShowQuestion(id))
            delay(LONGER_THAN_ONE_SAMPLE)
            viewModel.onIntent(QueueIntent.SetApplyToAll(on = true))

            viewModel.onIntent(checkNotNull(viewModel.state.value.question).answer(ConflictChoice.KeepBoth))

            val conflict = checkNotNull(JobSamples.waiting.state.conflict).id
            assertEquals(listOf(FakeJobQueue.Answer(id, conflict, ConflictChoice.KeepBoth, true)), queue.answers)
            assertNull(viewModel.state.value.question)
            delay(LONGER_THAN_ONE_SAMPLE)
            assertEquals(listOf(JobStatus.Running), viewModel.activeStatuses())
            // The speed of a running job is read every second, which would keep this test going for ever.
            queue.cancel(id)
        }

    @Test
    fun `leaving the question answers nothing`() =
        runTest(main.dispatcher) {
            val id = enqueueWaiting()
            val viewModel = viewModel()
            delay(LONGER_THAN_ONE_SAMPLE)
            viewModel.onIntent(QueueIntent.ShowQuestion(id))

            viewModel.onIntent(QueueIntent.AnswerLater)
            delay(LONGER_THAN_ONE_SAMPLE)

            assertNull(viewModel.state.value.question)
            assertEquals(emptyList<FakeJobQueue.Answer>(), queue.answers)
            assertEquals(listOf(JobStatus.WaitingForConflict), viewModel.activeStatuses())
            assertEquals(
                true,
                viewModel.state.value.chip
                    ?.waiting,
            )
        }

    private suspend fun enqueueFailed(): JobId =
        enqueue().also { queue.setState(JobSamples.failedCopy.state.copy(id = it)) }

    private fun QueueViewModel.failedOnChip() = state.value.chip?.failed

    private suspend fun chipAfterRestart(): ChipState? {
        val viewModel = viewModel()
        delay(LONGER_THAN_ONE_SAMPLE)
        return viewModel.state.value.chip
    }

    private suspend fun enqueueWaiting(): JobId =
        enqueue().also { queue.setState(JobSamples.waiting.state.copy(id = it)) }

    private fun QueueViewModel.activeStatuses() = state.value.active.map { it.state.status }

    private suspend fun enqueue(): JobId {
        queue.enqueue(JobRequest(JobKind.Copy, listOf(FsPath.root(VolumeId("sd")).child("a"))))
        return queue
            .observe()
            .value
            .last()
            .id
    }

    private fun viewModel(queue: JobQueue = this.queue) =
        QueueViewModel(
            ObserveJobsUseCase(queue),
            PauseJobUseCase(queue),
            ResumeJobUseCase(queue),
            CancelJobUseCase(queue),
            ClearFinishedUseCase(queue),
            ResolveConflictUseCase(queue),
            MarkFailuresSeenUseCase(queue),
            UnlockJobUseCase(volumes, queue),
        )

    private companion object {
        const val LONGER_THAN_ONE_SAMPLE = 600L
    }

    @Test
    fun `a job that waits for a password goes on with the right one only`() =
        runTest(main.dispatcher) {
            val (id, viewModel) = lockedJob()
            viewModel.onIntent(QueueIntent.EnterPassword(id))
            assertEquals(
                "a.zip",
                viewModel.state.value.password
                    ?.archive,
            )

            viewModel.onIntent(QueueIntent.Unlock(ArchivePassword("wrong")))
            assertEquals(
                FsError.PasswordNeeded,
                viewModel.state.value.password
                    ?.refusal,
            )
            assertEquals(listOf(JobStatus.Paused), viewModel.activeStatuses())

            viewModel.onIntent(QueueIntent.Unlock(ArchivePassword("secret")))
            assertNull(viewModel.state.value.password)
            delay(LONGER_THAN_ONE_SAMPLE)
            assertEquals(listOf(JobStatus.Queued), viewModel.activeStatuses())
            assertFalse("secret" in viewModel.state.value.toString())
        }

    @Test
    fun `the password dialog goes with its job, and can be left`() =
        runTest(main.dispatcher) {
            val (id, viewModel) = lockedJob()
            viewModel.onIntent(QueueIntent.EnterPassword(id))
            viewModel.onIntent(QueueIntent.LeavePassword)
            assertNull(viewModel.state.value.password)
            assertEquals(listOf(JobStatus.Paused), viewModel.activeStatuses())

            viewModel.onIntent(QueueIntent.EnterPassword(id))
            queue.cancel(id)
            delay(LONGER_THAN_ONE_SAMPLE)
            assertNull(viewModel.state.value.password)
        }

    @Test
    fun `the answer for a job that went meanwhile does not show for the next one`() =
        runTest(main.dispatcher) {
            val (first, _) = lockedJob()
            val (second, viewModel) = lockedJob("b.zip")
            val answer = volumes.startSlowUnlock()
            viewModel.onIntent(QueueIntent.EnterPassword(first))
            viewModel.onIntent(QueueIntent.Unlock(ArchivePassword("wrong")))
            queue.cancel(first)
            delay(LONGER_THAN_ONE_SAMPLE)
            viewModel.onIntent(QueueIntent.EnterPassword(second))
            val asked = viewModel.state.value.password
            assertEquals("b.zip", asked?.archive)

            answer.complete(Unit)
            delay(LONGER_THAN_ONE_SAMPLE)

            assertEquals(asked, viewModel.state.value.password)
        }

    private suspend fun lockedJob(name: String = "a.zip"): Pair<JobId, QueueViewModel> {
        val archive = volumes.homeFolder().child(name)
        storage.putFile(archive, ByteArray(1))
        volumes.locked[archive] = "secret"
        queue.enqueue(JobRequest(JobKind.Extract, listOf(archive), volumes.homeFolder(), newName = "a"))
        val job = queue.observe().value.last()
        queue.setState(job.copy(status = JobStatus.Paused, error = "PasswordNeeded"))
        return (job.id to viewModel()).also { delay(LONGER_THAN_ONE_SAMPLE) }
    }
}
