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

class RenameEntryUseCaseTest {
    private val jobs = FakeJobQueue()
    private val root = FsPath.root(VolumeId("sd"), caseInsensitive = true)
    private val file = root.child("a.txt")
    private val volumes = FakeVolumeRepository(InMemoryProvider(caseInsensitive = true), root, VolumeLimits.FAT32)
    private val renameEntry = RenameEntryUseCase(jobs, volumes)

    @Test
    fun `a name the volume refuses or an internal name is InvalidName and nothing is queued`() =
        runTest {
            for (name in listOf("a?.txt", "a.txt ", ".hemisphere-part-1-1", "")) {
                assertEquals(name, RenameEntryResult.Failed(FsError.InvalidName), renameEntry(file, name))
            }
            assertEquals(emptyList<JobRequest>(), jobs.enqueued)
        }

    @Test
    fun `a case-only rename is queued, and the same name is not`() =
        runTest {
            assertEquals(RenameEntryResult.Unchanged, renameEntry(file, "a.txt"))
            assertEquals(RenameEntryResult.Queued(JobId(1)), renameEntry(file, "A.txt"))
            assertEquals(listOf(JobRequest(JobKind.Rename, listOf(file), newName = "A.txt")), jobs.enqueued)
        }

    @Test
    fun `an entry in use by a job is reported as in use`() =
        runTest {
            jobs.refuseNext = true

            assertEquals(RenameEntryResult.InUse, renameEntry(file, "b.txt"))
        }

    @Test
    fun `the volume root cannot be renamed`() =
        runTest {
            assertEquals(RenameEntryResult.Failed(FsError.InvalidName), renameEntry(root, "b"))
        }
}
