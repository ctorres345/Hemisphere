package io.github.ctorres345.hemisphere.core.domain.trash

import io.github.ctorres345.hemisphere.core.model.JobId
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobRequest
import io.github.ctorres345.hemisphere.core.testing.FakeJobQueue
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class DeleteFromTrashUseCaseTest {
    private val jobs = FakeJobQueue()
    private val delete = DeleteFromTrashUseCase(jobs)

    @Test
    fun `the items are queued to be deleted for good, also one of unknown origin`() =
        runTest {
            val items = listOf(trashItem("sd", "aaaaaaaaaaa1"), trashItem("sd", "aaaaaaaaaaa2", knownOrigin = false))

            assertEquals(DeleteFromTrashResult.Queued(JobId(1)), delete(items))
            assertEquals(listOf(JobRequest(JobKind.DeleteFromTrash, items.map { it.place })), jobs.enqueued)
        }

    @Test
    fun `an item in use and an empty selection are reported`() =
        runTest {
            jobs.refuseNext = true
            assertEquals(DeleteFromTrashResult.InUse, delete(listOf(trashItem("sd", "aaaaaaaaaaa1"))))
            assertEquals(DeleteFromTrashResult.NothingSelected, delete(emptyList()))
        }
}
