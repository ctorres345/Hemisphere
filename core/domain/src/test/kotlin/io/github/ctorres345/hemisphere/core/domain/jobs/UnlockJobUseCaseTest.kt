package io.github.ctorres345.hemisphere.core.domain.jobs

import io.github.ctorres345.hemisphere.core.fs.testing.FakeVolumeRepository
import io.github.ctorres345.hemisphere.core.fs.testing.InMemoryProvider
import io.github.ctorres345.hemisphere.core.model.ArchivePassword
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobRequest
import io.github.ctorres345.hemisphere.core.model.JobState
import io.github.ctorres345.hemisphere.core.model.JobStatus
import io.github.ctorres345.hemisphere.core.model.insideArchive
import io.github.ctorres345.hemisphere.core.testing.FakeJobQueue
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class UnlockJobUseCaseTest {
    private val storage = InMemoryProvider()
    private val volumes = FakeVolumeRepository(storage)
    private val home = volumes.homeFolder()
    private val jobs = FakeJobQueue()
    private val unlock = UnlockJobUseCase(volumes, jobs)

    private fun locked(
        name: String,
        password: String,
    ): FsPath =
        home.child(name).also {
            storage.putFile(it, ByteArray(1))
            volumes.locked[it] = password
        }

    private suspend fun paused(
        kind: JobKind,
        vararg roots: FsPath,
    ): JobState {
        jobs.enqueue(JobRequest(kind, roots.toList(), home))
        val id = jobs.onlyJob().id
        jobs.pause(id)
        return jobs.onlyJob()
    }

    private fun FakeJobQueue.onlyJob() = observe().value.single()

    @Test
    fun `an extraction goes on with the right password only`() =
        runTest {
            val job = paused(JobKind.Extract, locked("a.zip", "one"))

            assertEquals(FsResult.Err(FsError.PasswordNeeded), unlock(job, ArchivePassword("two")))
            assertEquals(JobStatus.Paused, jobs.onlyJob().status)
            assertEquals(FsResult.Ok(Unit), unlock(job, ArchivePassword("one")))
            assertEquals(JobStatus.Queued, jobs.onlyJob().status)
        }

    @Test
    fun `a copy takes the password of the first archive that is still locked`() =
        runTest {
            val first = locked("a.zip", "one")
            val second = locked("b.7z", "two")
            val job = paused(JobKind.Copy, first.insideArchive().child("x"), second.insideArchive().child("y"))

            assertEquals(FsResult.Ok(Unit), unlock(job, ArchivePassword("one")))
            assertEquals(FsResult.Err(FsError.PasswordNeeded), unlock(job, ArchivePassword("one")))
            assertEquals(FsResult.Ok(Unit), unlock(job, ArchivePassword("two")))
        }

    @Test
    fun `a job whose archive was unlocked meanwhile or is gone finds that out itself`() =
        runTest {
            val archive = locked("a.zip", "one")
            val job = paused(JobKind.Extract, archive)
            volumes.unlock(archive, ArchivePassword("one"))

            assertEquals(FsResult.Ok(Unit), unlock(job, ArchivePassword("any")))
            assertEquals(JobStatus.Queued, jobs.onlyJob().status)
        }
}
