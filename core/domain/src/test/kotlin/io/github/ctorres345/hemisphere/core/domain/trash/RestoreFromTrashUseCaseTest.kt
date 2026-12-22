package io.github.ctorres345.hemisphere.core.domain.trash

import io.github.ctorres345.hemisphere.core.model.JobId
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobRequest
import io.github.ctorres345.hemisphere.core.testing.FakeJobQueue
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class RestoreFromTrashUseCaseTest {
    private val jobs = FakeJobQueue()
    private val restore = RestoreFromTrashUseCase(jobs)
    private val item = trashItem("sd", "aaaaaaaaaaa1")

    @Test
    fun `the items' Trash folders are queued as one restore`() =
        runTest {
            val other = trashItem("primary", "aaaaaaaaaaa2")

            assertEquals(RestoreFromTrashResult.Queued(JobId(1)), restore(listOf(item, other)))
            assertEquals(listOf(JobRequest(JobKind.Restore, listOf(item.place, other.place))), jobs.enqueued)
        }

    @Test
    fun `one item of unknown origin refuses the restore and queues nothing`() =
        runTest {
            val lost = trashItem("sd", "aaaaaaaaaaa2", knownOrigin = false)

            assertEquals(RestoreFromTrashResult.UnknownOrigin, restore(listOf(item, lost)))
            assertEquals(emptyList<JobRequest>(), jobs.enqueued)
        }

    @Test
    fun `an item in use and an empty selection are reported`() =
        runTest {
            jobs.refuseNext = true
            assertEquals(RestoreFromTrashResult.InUse, restore(listOf(item)))
            assertEquals(RestoreFromTrashResult.NothingSelected, restore(emptyList()))
        }
}
