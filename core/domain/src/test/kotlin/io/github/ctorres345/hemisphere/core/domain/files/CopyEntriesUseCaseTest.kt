package io.github.ctorres345.hemisphere.core.domain.files

import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.JobId
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobRequest
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.testing.FakeJobQueue
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class CopyEntriesUseCaseTest {
    private val jobs = FakeJobQueue()
    private val copyEntries = CopyEntriesUseCase(jobs)
    private val root = FsPath.root(VolumeId("sd"))
    private val games = root.child("Games")

    @Test
    fun `copying a folder into itself is refused and nothing is queued`() =
        runTest {
            assertEquals(CopyEntriesResult.DestinationInsideSource, copyEntries(listOf(games), games))
            assertEquals(
                CopyEntriesResult.DestinationInsideSource,
                copyEntries(listOf(root.child("a.txt"), games), games.child("Saves").child("Old")),
            )
            assertEquals(emptyList<JobRequest>(), jobs.enqueued)
        }

    @Test
    fun `on a case-insensitive volume a folder differing only by case is still the same folder`() =
        runTest {
            val fat = FsPath.root(VolumeId("fat"), caseInsensitive = true)

            val result = copyEntries(listOf(fat.child("ROMs")), fat.child("roms").child("x"))

            assertEquals(CopyEntriesResult.DestinationInsideSource, result)
        }

    @Test
    fun `a sibling whose name starts like the source is not inside it`() =
        runTest {
            val result = copyEntries(listOf(games), root.child("Games 2"))

            assertEquals(CopyEntriesResult.Queued(JobId(1)), result)
            assertEquals(JobRequest(JobKind.Copy, listOf(games), root.child("Games 2")), jobs.enqueued.single())
        }

    @Test
    fun `the parent folder and another volume are fine destinations`() =
        runTest {
            assertEquals(CopyEntriesResult.Queued(JobId(1)), copyEntries(listOf(games.child("a.bin")), root))
            val internal = FsPath.root(VolumeId("primary")).child("Games")
            assertEquals(CopyEntriesResult.Queued(JobId(2)), copyEntries(listOf(games), internal))
        }

    @Test
    fun `a busy path and an empty selection are reported`() =
        runTest {
            jobs.refuseNext = true
            assertEquals(CopyEntriesResult.InUse, copyEntries(listOf(games), root.child("Other")))
            assertEquals(CopyEntriesResult.NothingSelected, copyEntries(emptyList(), root))
        }
}
