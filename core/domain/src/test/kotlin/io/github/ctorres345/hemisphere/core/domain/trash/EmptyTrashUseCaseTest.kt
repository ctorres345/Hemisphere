package io.github.ctorres345.hemisphere.core.domain.trash

import io.github.ctorres345.hemisphere.core.model.JobId
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobRequest
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.testing.FakeJobQueue
import io.github.ctorres345.hemisphere.core.testing.FakeTrashRepository
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class EmptyTrashUseCaseTest {
    private val sd = listOf(trashItem("sd", "aaaaaaaaaaa1"), trashItem("sd", "aaaaaaaaaaa2", knownOrigin = false))
    private val internal = trashItem("primary", "aaaaaaaaaaa3")
    private val trash = FakeTrashRepository(sd + internal)
    private val jobs = FakeJobQueue()
    private val empty = EmptyTrashUseCase(trash, jobs)

    private fun request(
        items: List<String>,
        volume: String,
    ) = JobRequest(
        JobKind.DeleteFromTrash,
        listOf(trashItem(volume, "x").place.parent().parent()),
        options = items.joinToString(","),
    )

    @Test
    fun `emptying all queues one job per volume, on its Trash folder`() =
        runTest {
            assertEquals(EmptyTrashResult.Queued(listOf(JobId(1), JobId(2))), empty())
            assertEquals(
                listOf(
                    request(listOf("aaaaaaaaaaa1", "aaaaaaaaaaa2"), "sd"),
                    request(listOf("aaaaaaaaaaa3"), "primary"),
                ),
                jobs.enqueued,
            )
        }

    @Test
    fun `emptying one volume leaves the others`() =
        runTest {
            assertEquals(EmptyTrashResult.Queued(listOf(JobId(1))), empty(VolumeId("primary")))
            assertEquals(listOf(request(listOf("aaaaaaaaaaa3"), "primary")), jobs.enqueued)
        }

    @Test
    fun `a volume whose Trash is in use is reported and the others still go`() =
        runTest {
            jobs.refuseNext = true

            assertEquals(EmptyTrashResult.Queued(listOf(JobId(1)), listOf(VolumeId("sd"))), empty())
        }

    @Test
    fun `an empty Trash queues nothing`() =
        runTest {
            assertEquals(EmptyTrashResult.AlreadyEmpty, empty(VolumeId("usb")))
            assertEquals(emptyList<JobRequest>(), jobs.enqueued)
        }
}
