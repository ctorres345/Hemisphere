package io.github.ctorres345.hemisphere.core.jobs.trash

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TrashRepairTest {
    private val kit = TrashTestKit()

    @After
    fun tearDown() = kit.close()

    private suspend fun info(
        id: String,
        name: String,
    ) = kit.file(kit.trash.infoFile(id), TrashInfo(listOf(name), TrashTestKit.NOW).text())

    @Test
    fun `a listing that fails as NotFound on an id folder that holds an entry deletes nothing`() =
        runBlocking<Unit> {
            kit.folder(kit.trash.folder)
            kit.folder(kit.trash.info)
            kit.folder(kit.trash.files)
            info("flakycard001", "a")
            kit.folder(kit.trash.idFolder("flakycard001"))
            kit.file(kit.trash.idFolder("flakycard001").child("a"))
            kit.provider.listNotFound = kit.trash.idFolder("flakycard001")
            kit.provider.statNotFound = kit.trash.idFolder("flakycard001")

            assertFalse("the scan tries again later", kit.scan.onMount(kit.root.volume))

            assertTrue(kit.exists(kit.trash.infoFile("flakycard001")))
            assertTrue(kit.exists(kit.trash.idFolder("flakycard001").child("a")))
        }

    @Test
    fun `the scan waits for an item that holds the volume lock between its info file and its move`() =
        runBlocking<Unit> {
            val photo = kit.root.child("holiday.jpg")
            kit.file(photo)
            kit.folder(kit.trash.folder)
            kit.folder(kit.trash.info)
            kit.folder(kit.trash.files)
            val scanned = CompletableDeferred<Boolean>()
            kit.locks.withVolumes(setOf(kit.root.volume)) {
                info("midwayitem01", "holiday.jpg")
                kit.folder(kit.trash.idFolder("midwayitem01"))
                launch(Dispatchers.Default) { scanned.complete(kit.scan.onMount(kit.root.volume)) }
                delay(SCAN_WAIT_MS)
                assertFalse(scanned.isCompleted)
                kit.provider.move(photo, kit.trash.idFolder("midwayitem01").child("holiday.jpg"))
            }

            assertTrue(scanned.await())
            assertTrue(kit.exists(kit.trash.infoFile("midwayitem01")))
            assertEquals(
                listOf("midwayitem01"),
                kit.jobs.database
                    .trash()
                    .onVolume(kit.root.volume.value)
                    .map { it.trashName },
            )
        }

    @Test
    fun `info files whose names are not ids are never read, repaired or indexed`() =
        runBlocking<Unit> {
            kit.folder(kit.trash.folder)
            kit.folder(kit.trash.info)
            kit.folder(kit.trash.files)
            val text = TrashInfo(listOf("a"), TrashTestKit.NOW).text()
            kit.file(kit.trash.info.child("..trashinfo"), text)
            kit.file(kit.trash.info.child("...trashinfo"), text)
            kit.file(kit.trash.files.child("keep.txt"))

            assertTrue(kit.scan.onMount(kit.root.volume))

            assertTrue(kit.exists(kit.trash.info.child("..trashinfo")))
            assertTrue(kit.exists(kit.trash.files.child("keep.txt")))
            assertEquals(
                emptyList<Any>(),
                kit.jobs.database
                    .trash()
                    .onVolume(kit.root.volume.value),
            )
        }

    @Test
    fun `a crash after the info file and before the move is repaired by the mount scan`() =
        runBlocking<Unit> {
            kit.support.hasTrash(kit.root.volume)
            info("crashedempty", "a.txt")
            kit.folder(kit.trash.idFolder("crashedempty"))
            info("crashednodir", "b.txt")
            info("trashedokay1", "c.txt")
            kit.folder(kit.trash.idFolder("trashedokay1"))
            kit.file(kit.trash.idFolder("trashedokay1").child("c.txt"))

            assertTrue(kit.scan.onMount(kit.root.volume))

            assertEquals(listOf("trashedokay1.trashinfo"), kit.names(kit.trash.info))
            assertEquals(listOf("trashedokay1"), kit.names(kit.trash.files))
            assertEquals(
                listOf("trashedokay1"),
                kit.jobs.database
                    .trash()
                    .onVolume(kit.root.volume.value)
                    .map { it.trashName },
            )
        }

    @Test
    fun `an id held by an unfinished job is skipped`() =
        runBlocking<Unit> {
            kit.support.hasTrash(kit.root.volume)
            info("heldbyajob01", "a.txt")
            kit.claimingJob(kit.trash.infoFile("heldbyajob01"))

            assertTrue(kit.scan.onMount(kit.root.volume))

            assertTrue(kit.exists(kit.trash.infoFile("heldbyajob01")))
            assertEquals(
                emptyList<String>(),
                kit.jobs.database
                    .trash()
                    .onVolume(kit.root.volume.value)
                    .map { it.trashName },
            )
        }

    @Test
    fun `an info file of another version is left alone`() =
        runBlocking<Unit> {
            kit.support.hasTrash(kit.root.volume)
            kit.file(
                kit.trash.infoFile("fromthefutur"),
                "[Trash Info]\nPath=a.txt\nDeletionDate=2026-12-17T08:30:05\nX-Hemisphere-Version=2\n",
            )

            assertTrue(kit.scan.onMount(kit.root.volume))

            assertTrue(kit.exists(kit.trash.infoFile("fromthefutur")))
        }

    @Test
    fun `a volume that never had Trash is scanned without making it`() =
        runBlocking<Unit> {
            assertTrue(kit.scan.onMount(kit.root.volume))

            assertFalse(kit.exists(kit.trash.folder))
        }

    private companion object {
        const val SCAN_WAIT_MS = 300L
    }
}
