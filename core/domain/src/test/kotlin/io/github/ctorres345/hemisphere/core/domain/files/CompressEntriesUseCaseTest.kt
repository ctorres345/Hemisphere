package io.github.ctorres345.hemisphere.core.domain.files

import io.github.ctorres345.hemisphere.core.fs.testing.FakeVolumeRepository
import io.github.ctorres345.hemisphere.core.fs.testing.InMemoryProvider
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.JobId
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobRequest
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.model.VolumeLimits
import io.github.ctorres345.hemisphere.core.testing.FakeJobQueue
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class CompressEntriesUseCaseTest {
    private val jobs = FakeJobQueue()
    private val memory = InMemoryProvider(caseInsensitive = true)
    private val root = FsPath.root(VolumeId("sd"), caseInsensitive = true)
    private val sources = listOf(root.child("GBA"), root.child("a.txt"))
    private val compress = CompressEntriesUseCase(jobs, FakeVolumeRepository(memory, root, VolumeLimits.FAT32))

    @Test
    fun `the files go into one zip with the name given`() =
        runTest {
            assertEquals(CompressEntriesResult.Queued(JobId(1)), compress(sources, root, "saves.zip"))

            val expected = JobRequest(JobKind.Compress, sources, root, newName = "saves.zip")
            assertEquals(listOf(expected), jobs.enqueued)
        }

    @Test
    fun `a name that is taken or refused is told and nothing is queued`() =
        runTest {
            memory.addFolder(root.child("Saves.zip"))

            for ((name, error) in listOf(
                "saves.ZIP" to FsError.AlreadyExists,
                "a:b.zip" to FsError.InvalidName,
                ".hemisphere-part-1.zip" to FsError.InvalidName,
            )) {
                assertEquals(name, CompressEntriesResult.Failed(error), compress(sources, root, name))
            }
            val gone = FsPath.root(VolumeId("usb"))
            assertEquals(
                CompressEntriesResult.Failed(FsError.VolumeUnavailable),
                compress(sources, gone, "saves.zip"),
            )
            assertEquals(emptyList<JobRequest>(), jobs.enqueued)
        }

    @Test
    fun `files in use by a job are reported as in use`() =
        runTest {
            jobs.refuseNext = true

            assertEquals(CompressEntriesResult.InUse, compress(sources, root, "saves.zip"))
        }
}
