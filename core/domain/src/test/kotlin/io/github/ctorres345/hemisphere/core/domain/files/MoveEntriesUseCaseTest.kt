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

class MoveEntriesUseCaseTest {
    private val jobs = FakeJobQueue()
    private val moveEntries = MoveEntriesUseCase(jobs)
    private val root = FsPath.root(VolumeId("sd"))
    private val games = root.child("Games")

    @Test
    fun `moving a folder into itself is refused and nothing is queued`() =
        runTest {
            assertEquals(MoveEntriesResult.DestinationInsideSource, moveEntries(listOf(games), games))
            assertEquals(
                MoveEntriesResult.DestinationInsideSource,
                moveEntries(listOf(root.child("a.txt"), games), games.child("Saves").child("Old")),
            )
            assertEquals(emptyList<JobRequest>(), jobs.enqueued)
        }

    @Test
    fun `moving an entry into the folder it is already in is refused`() =
        runTest {
            assertEquals(MoveEntriesResult.AlreadyThere, moveEntries(listOf(games.child("a.bin")), games))
            assertEquals(
                MoveEntriesResult.AlreadyThere,
                moveEntries(listOf(games, root.child("Other").child("b")), root),
            )
            assertEquals(emptyList<JobRequest>(), jobs.enqueued)
        }

    @Test
    fun `on a case-insensitive volume a folder differing only by case is still the same folder`() =
        runTest {
            val fat = FsPath.root(VolumeId("fat"), caseInsensitive = true)

            assertEquals(
                MoveEntriesResult.DestinationInsideSource,
                moveEntries(listOf(fat.child("ROMs")), fat.child("roms").child("x")),
            )
            assertEquals(
                MoveEntriesResult.AlreadyThere,
                moveEntries(listOf(fat.child("ROMs").child("a")), fat.child("roms")),
            )
        }

    @Test
    fun `a sibling folder, a parent and another volume are fine destinations`() =
        runTest {
            assertEquals(MoveEntriesResult.Queued(JobId(1)), moveEntries(listOf(games), root.child("Games 2")))
            assertEquals(JobRequest(JobKind.Move, listOf(games), root.child("Games 2")), jobs.enqueued.single())
            assertEquals(
                MoveEntriesResult.Queued(JobId(2)),
                moveEntries(listOf(games.child("Saves").child("a")), games),
            )
            val internal = FsPath.root(VolumeId("primary")).child("Games")
            assertEquals(MoveEntriesResult.Queued(JobId(3)), moveEntries(listOf(games), internal))
        }

    @Test
    fun `a busy path and an empty selection are reported`() =
        runTest {
            jobs.refuseNext = true
            assertEquals(MoveEntriesResult.InUse, moveEntries(listOf(games), root.child("Other")))
            assertEquals(MoveEntriesResult.NothingSelected, moveEntries(emptyList(), root))
        }
}
