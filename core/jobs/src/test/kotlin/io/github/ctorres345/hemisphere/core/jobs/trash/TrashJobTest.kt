package io.github.ctorres345.hemisphere.core.jobs.trash

import io.github.ctorres345.hemisphere.core.jobs.RecordType
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobRequest
import io.github.ctorres345.hemisphere.core.model.JobStatus
import io.github.ctorres345.hemisphere.core.model.encode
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
class TrashJobTest {
    private val kit = TrashTestKit()

    @After
    fun tearDown() = kit.close()

    @Test
    fun `the info text matches the pinned sample, and reads back`() {
        val info = TrashInfo(listOf("My Files", "50% off\nnow", "Ñandú.txt"), TrashTestKit.NOW)

        assertEquals(
            "[Trash Info]\n" +
                "Path=My%20Files/50%25%20off%0Anow/%C3%91and%C3%BA.txt\n" +
                "DeletionDate=2026-12-17T08:30:05\n" +
                "X-Hemisphere-Version=1\n",
            info.text(),
        )
        assertEquals(info, TrashInfo.parse(info.text()))
    }

    @Test
    fun `trashing writes the info file, then the folder, then moves the entry in`() =
        runBlocking<Unit> {
            val photo = kit.root.child("holiday.jpg")
            kit.file(photo, "sun")

            assertEquals(JobStatus.Done, kit.run(JobRequest(JobKind.Trash, listOf(photo))))

            val steps = kit.provider.log.filter { "aaaaaaaaaaa1" in it }
            assertEquals(
                listOf(
                    "write .Trash-hemisphere/info/aaaaaaaaaaa1.trashinfo",
                    "mkdir .Trash-hemisphere/files/aaaaaaaaaaa1",
                    "move holiday.jpg -> .Trash-hemisphere/files/aaaaaaaaaaa1/holiday.jpg",
                ),
                steps,
            )
            assertFalse(kit.exists(photo))
            assertEquals("sun", kit.text(kit.trash.idFolder("aaaaaaaaaaa1").child("holiday.jpg")))
            assertEquals(
                TrashInfo(listOf("holiday.jpg"), TrashTestKit.NOW).text(),
                kit.text(kit.trash.infoFile("aaaaaaaaaaa1")),
            )
            assertTrue(kit.exists(kit.trash.folder.child(".nomedia")))
            val undo = kit.lastJobRecords().single()
            assertEquals(RecordType.UndoStep.name, undo.type)
            assertEquals(photo.encode(), undo.path)
            assertEquals("aaaaaaaaaaa1", undo.detail)
            val row =
                kit.jobs.database
                    .trash()
                    .onVolume(photo.volume.value)
                    .single()
            assertEquals("aaaaaaaaaaa1" to photo.encode(), row.trashName to row.originalPath)
        }

    @Test
    fun `a failed info write fails the item and leaves it in place`() =
        runBlocking<Unit> {
            val photo = kit.root.child("holiday.jpg")
            kit.file(photo)
            kit.provider.failWritesEndingWith = ".trashinfo"

            assertEquals(JobStatus.Failed, kit.run(JobRequest(JobKind.Trash, listOf(photo))))

            assertTrue(kit.exists(photo))
            assertEquals(emptyList<String>(), kit.names(kit.trash.files))
            assertEquals(emptyList<String>(), kit.names(kit.trash.info))
            assertEquals(RecordType.Failure.name, kit.lastJobRecords().single().type)
            assertTrue(kit.provider.log.none { it.startsWith("delete holiday") })
        }

    @Test
    fun `a failed move takes back the info file and the id folder, and the next item still goes`() =
        runBlocking<Unit> {
            val first = kit.root.child("a.txt")
            val second = kit.root.child("b.txt")
            kit.file(first)
            kit.file(second)
            kit.provider.failMoves = true

            assertEquals(JobStatus.Failed, kit.run(JobRequest(JobKind.Trash, listOf(first))))
            assertTrue(kit.exists(first))
            assertEquals(emptyList<String>(), kit.names(kit.trash.files))
            assertEquals(emptyList<String>(), kit.names(kit.trash.info))

            kit.provider.failMoves = false
            assertEquals(JobStatus.Done, kit.run(JobRequest(JobKind.Trash, listOf(first, second))))
            assertEquals(listOf("aaaaaaaaaaa2", "aaaaaaaaaaa3"), kit.names(kit.trash.files))
        }

    @Test
    fun `a move that reports an error after the entry reached its id folder keeps its info file`() =
        runBlocking<Unit> {
            val photo = kit.root.child("holiday.jpg")
            kit.file(photo)
            kit.provider.failAfterMove = true

            assertEquals(JobStatus.Done, kit.run(JobRequest(JobKind.Trash, listOf(photo))))

            assertTrue(kit.exists(kit.trash.idFolder("aaaaaaaaaaa1").child("holiday.jpg")))
            assertTrue(kit.exists(kit.trash.infoFile("aaaaaaaaaaa1")))
        }

    @Test
    fun `an info file whose path climbs out of the volume is not read`() {
        val text = TrashInfo(listOf("a"), TrashTestKit.NOW).text()

        assertEquals(null, TrashInfo.parse(text.replace("Path=a", "Path=..%2F..")))
        assertEquals(null, TrashInfo.parse(text.replace("Path=a", "Path=../a")))
    }

    @Test
    fun `a resumed item whose entry already reached its id folder is done and keeps its files`() =
        runBlocking<Unit> {
            val photo = kit.root.child("holiday.jpg")
            kit.folder(kit.trash.folder)
            kit.folder(kit.trash.info)
            kit.folder(kit.trash.files)
            kit.file(kit.trash.infoFile("stoppedjob01"), TrashInfo(listOf("holiday.jpg"), TrashTestKit.NOW).text())
            kit.folder(kit.trash.idFolder("stoppedjob01"))
            kit.file(kit.trash.idFolder("stoppedjob01").child("holiday.jpg"))

            assertEquals(JobStatus.Done, kit.resumeStopped(listOf(photo), kit.trash.infoFile("stoppedjob01")))

            assertTrue(kit.exists(kit.trash.infoFile("stoppedjob01")))
            assertTrue(kit.exists(kit.trash.idFolder("stoppedjob01").child("holiday.jpg")))
            assertEquals(
                listOf("stoppedjob01"),
                kit.jobs.database
                    .trash()
                    .onVolume(kit.root.volume.value)
                    .map { it.trashName },
            )
        }

    @Test
    fun `a resumed item stopped before its move takes back its info file and trashes again`() =
        runBlocking<Unit> {
            val photo = kit.root.child("holiday.jpg")
            kit.file(photo)
            kit.folder(kit.trash.folder)
            kit.folder(kit.trash.info)
            kit.folder(kit.trash.files)
            kit.file(kit.trash.infoFile("stoppedjob01"), TrashInfo(listOf("holiday.jpg"), TrashTestKit.NOW).text())

            assertEquals(JobStatus.Done, kit.resumeStopped(listOf(photo), kit.trash.infoFile("stoppedjob01")))

            assertFalse(kit.exists(kit.trash.infoFile("stoppedjob01")))
            assertFalse(kit.exists(photo))
            assertTrue(kit.exists(kit.trash.idFolder("aaaaaaaaaaa1").child("holiday.jpg")))
            assertTrue(kit.exists(kit.trash.infoFile("aaaaaaaaaaa1")))
        }

    @Test
    fun `a resumed item whose id folder holds something else fails and deletes nothing`() =
        runBlocking<Unit> {
            val photo = kit.root.child("holiday.jpg")
            kit.file(photo)
            kit.folder(kit.trash.folder)
            kit.folder(kit.trash.info)
            kit.folder(kit.trash.files)
            kit.file(kit.trash.infoFile("stoppedjob01"), TrashInfo(listOf("holiday.jpg"), TrashTestKit.NOW).text())
            kit.folder(kit.trash.idFolder("stoppedjob01"))
            kit.file(kit.trash.idFolder("stoppedjob01").child("other.txt"))

            assertEquals(JobStatus.Failed, kit.resumeStopped(listOf(photo), kit.trash.infoFile("stoppedjob01")))

            assertTrue(kit.exists(photo))
            assertTrue(kit.exists(kit.trash.infoFile("stoppedjob01")))
            assertTrue(kit.exists(kit.trash.idFolder("stoppedjob01").child("other.txt")))
        }

    @Test
    fun `the volume root and the Trash folder itself are never trashed`() =
        runBlocking<Unit> {
            kit.support.hasTrash(kit.root.volume)

            assertEquals(JobStatus.Failed, kit.run(JobRequest(JobKind.Trash, listOf(kit.trash.folder))))
            assertTrue(kit.exists(kit.trash.folder))
        }
}
