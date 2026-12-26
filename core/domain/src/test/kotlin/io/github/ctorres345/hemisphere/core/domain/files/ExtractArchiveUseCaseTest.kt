package io.github.ctorres345.hemisphere.core.domain.files

import io.github.ctorres345.hemisphere.core.fs.testing.FakeVolumeRepository
import io.github.ctorres345.hemisphere.core.fs.testing.InMemoryProvider
import io.github.ctorres345.hemisphere.core.model.ArchivePassword
import io.github.ctorres345.hemisphere.core.model.JobId
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobRequest
import io.github.ctorres345.hemisphere.core.model.JobState
import io.github.ctorres345.hemisphere.core.model.JobStatus
import io.github.ctorres345.hemisphere.core.testing.FakeJobQueue
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExtractArchiveUseCaseTest {
    private val jobs = FakeJobQueue()
    private val storage = InMemoryProvider()
    private val volumes = FakeVolumeRepository(storage)
    private val extract = ExtractArchiveUseCase(jobs, volumes)
    private val folder = volumes.homeFolder().child("Games")
    private val archive = folder.child("My game.ZIP")

    @Test
    fun `an archive goes into a folder of its name`() =
        runTest {
            assertEquals(ExtractArchiveResult.Queued(JobId(1)), extract(archive, folder))
            assertEquals(
                JobRequest(JobKind.Extract, listOf(archive), folder, newName = "My game"),
                jobs.enqueued.single(),
            )
        }

    @Test
    fun `another file is refused and nothing is queued`() =
        runTest {
            assertEquals(ExtractArchiveResult.NotAnArchive, extract(folder.child("a.txt"), folder))
            assertEquals(emptyList<JobRequest>(), jobs.enqueued)
        }

    @Test
    fun `an archive in use is reported`() =
        runTest {
            jobs.refuseNext = true
            assertEquals(ExtractArchiveResult.InUse, extract(archive, folder))
        }

    @Test
    fun `the counts that may change are those of the new folder, not of one called as the archive`() {
        val job =
            JobState(JobId(1), JobKind.Extract, JobStatus.Done, roots = listOf(archive), destination = folder)

        assertTrue(folder.child("My game").child("sub") in ChangedFolders(listOf(job)))
        assertFalse(folder.child("Other") in ChangedFolders(listOf(job)))
    }

    @Test
    fun `an archive that needs a password is not queued before it is unlocked`() =
        runTest {
            storage.putFile(archive, ByteArray(1))
            volumes.locked[archive] = "secret"
            assertEquals(ExtractArchiveResult.Locked, extract(archive, folder))
            assertEquals(emptyList<JobRequest>(), jobs.enqueued)

            volumes.unlock(archive, ArchivePassword("secret"))
            assertEquals(ExtractArchiveResult.Queued(JobId(1)), extract(archive, folder))
        }

    @Test
    fun `a packed tar is not read to look for a password it cannot have`() =
        runTest {
            val tar = folder.child("a.tar.gz")
            storage.putFile(tar, ByteArray(1))
            volumes.locked[tar] = "secret"

            assertEquals(ExtractArchiveResult.Queued(JobId(1)), extract(tar, folder))
        }
}
