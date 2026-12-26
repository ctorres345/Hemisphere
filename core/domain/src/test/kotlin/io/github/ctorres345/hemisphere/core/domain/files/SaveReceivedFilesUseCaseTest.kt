package io.github.ctorres345.hemisphere.core.domain.files

import io.github.ctorres345.hemisphere.core.fs.testing.FakeVolumeRepository
import io.github.ctorres345.hemisphere.core.fs.testing.InMemoryProvider
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.ReceivedFile
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.model.VolumeLimits
import io.github.ctorres345.hemisphere.core.testing.FakeJobQueue
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SaveReceivedFilesUseCaseTest {
    private val jobs = FakeJobQueue()
    private val kept = mutableListOf<List<ReceivedFile>>()

    private fun root(limits: VolumeLimits) =
        FsPath.root(VolumeId("sd"), caseInsensitive = limits.caseInsensitive).child("Download")

    private fun save(limits: VolumeLimits = VolumeLimits.NONE) =
        SaveReceivedFilesUseCase(
            jobs,
            FakeVolumeRepository(InMemoryProvider(), FsPath.root(VolumeId("sd")), limits),
        ) { kept += it }

    private suspend fun savedNames(
        vararg names: String,
        limits: VolumeLimits = VolumeLimits.NONE,
    ): List<String?> {
        val files = names.mapIndexed { i, name -> ReceivedFile("content://a/$i", name) }
        assertEquals(SaveReceivedFilesResult.Queued, save(limits)(files, root(limits)))
        return jobs.enqueued.last().createdNames
    }

    @Test
    fun `the job goes into the folder, and access is kept for it`() =
        runTest {
            val files = listOf(ReceivedFile("content://a/1", "a.jpg", 5))
            val folder = root(VolumeLimits.NONE)

            assertEquals(SaveReceivedFilesResult.Queued, save()(files, folder))

            val job = jobs.enqueued.single()
            assertEquals(JobKind.Receive, job.kind)
            assertEquals(folder, job.destination)
            assertEquals(listOf(files), kept)
        }

    @Test
    fun `a name never leads out of the folder or takes one of the app's own names`() =
        runTest {
            assertEquals(
                listOf(
                    "passwd",
                    "evil",
                    "file",
                    "file (2)",
                    "file (3)",
                    "_.trash-HEMISPHERE",
                    "_.hemisphere-part-1",
                    "a_b",
                ),
                savedNames(
                    "../../etc/passwd",
                    "..\\evil",
                    "..",
                    "a/",
                    " ",
                    ".trash-HEMISPHERE",
                    ".hemisphere-part-1",
                    "a\u0000b",
                ),
            )
        }

    @Test
    fun `a name cannot turn its text around to hide its ending`() =
        runTest {
            assertEquals(listOf("photogpj.apk"), savedNames("photo\u202Egpj.apk"))
        }

    @Test
    fun `the volume's name rules apply, and two files with one name are both saved`() =
        runTest {
            assertEquals(
                listOf("a_b_.txt", "Dot", "same.jpg", "SAME (2).jpg", "file"),
                savedNames("a:b?.txt", "Dot. .", "same.jpg", "SAME.jpg", "...", limits = VolumeLimits.FAT32),
            )
        }

    @Test
    fun `a name that is too long keeps its ending`() =
        runTest {
            val (long, emoji, noStem) =
                savedNames(
                    "a".repeat(300) + ".jpg",
                    "😀".repeat(100) + ".png",
                    "." + "é".repeat(200),
                )

            assertEquals("a".repeat(251) + ".jpg", long)
            assertEquals("😀".repeat(62) + ".png", emoji)
            assertTrue(VolumeLimits.NONE.fitsLength(noStem!!))
        }

    @Test(timeout = 5_000)
    fun `an endless name is cut without trying each length`() {
        val limits = VolumeLimits.NONE
        assertTrue(limits.fitsLength(savedName("a".repeat(500_000) + ".jpg", limits)))
        assertTrue(limits.fitsLength(savedName("a." + "😀".repeat(250_000), limits)))
    }

    @Test
    fun `a folder in use and a volume that is gone are told, and no access is kept`() =
        runTest {
            val files = listOf(ReceivedFile("content://a/1", "a"))
            jobs.refuseNext = true

            assertEquals(SaveReceivedFilesResult.InUse, save()(files, root(VolumeLimits.NONE)))
            assertEquals(
                SaveReceivedFilesResult.Failed(FsError.VolumeUnavailable),
                save()(files, FsPath.root(VolumeId("gone"))),
            )
            assertEquals(emptyList<List<ReceivedFile>>(), kept)
        }
}
