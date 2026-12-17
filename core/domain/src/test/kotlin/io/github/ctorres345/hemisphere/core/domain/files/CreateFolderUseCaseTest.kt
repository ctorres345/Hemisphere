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

class CreateFolderUseCaseTest {
    private val jobs = FakeJobQueue()
    private val memory = InMemoryProvider(caseInsensitive = true)
    private val root = FsPath.root(VolumeId("sd"), caseInsensitive = true)
    private val createFolder = CreateFolderUseCase(jobs, FakeVolumeRepository(memory, root, VolumeLimits.FAT32))

    @Test
    fun `a folder name with a colon on FAT32 is refused with InvalidName`() =
        runTest {
            assertEquals(CreateFolderResult.Failed(FsError.InvalidName), createFolder(root, "Saves: old"))
            assertEquals(emptyList<JobRequest>(), jobs.enqueued)
        }

    @Test
    fun `a name ending in a dot, an empty name and an internal name in any case are refused`() =
        runTest {
            for (name in listOf(
                "Saves.",
                "",
                ".hemisphere-rename-3",
                ".Trash-hemisphere",
                ".TRASH-HEMISPHERE",
                ".Hemisphere-Part-1",
            )) {
                assertEquals(name, CreateFolderResult.Failed(FsError.InvalidName), createFolder(root, name))
            }
            assertEquals(emptyList<JobRequest>(), jobs.enqueued)
        }

    @Test
    fun `a taken name is refused before anything is queued, also by case`() =
        runTest {
            memory.addFolder(root.child("Saves"))

            assertEquals(CreateFolderResult.Failed(FsError.AlreadyExists), createFolder(root, "saves"))
            assertEquals(emptyList<JobRequest>(), jobs.enqueued)
        }

    @Test
    fun `a free name queues a short job whose root is the new folder`() =
        runTest {
            assertEquals(CreateFolderResult.Queued(JobId(1)), createFolder(root, "Saves"))
            assertEquals(listOf(JobRequest(JobKind.CreateFolder, listOf(root.child("Saves")))), jobs.enqueued)
        }

    @Test
    fun `a folder in use by a job is reported as in use`() =
        runTest {
            jobs.refuseNext = true

            assertEquals(CreateFolderResult.InUse, createFolder(root, "Saves"))
        }

    @Test
    fun `an unmounted volume is reported and nothing is queued`() =
        runTest {
            val gone = FsPath.root(VolumeId("usb"))

            assertEquals(CreateFolderResult.Failed(FsError.VolumeUnavailable), createFolder(gone, "Saves"))
            assertEquals(emptyList<JobRequest>(), jobs.enqueued)
        }
}
