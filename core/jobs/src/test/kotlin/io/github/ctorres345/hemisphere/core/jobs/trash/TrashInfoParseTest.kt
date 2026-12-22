package io.github.ctorres345.hemisphere.core.jobs.trash

import io.github.ctorres345.hemisphere.core.model.JobStatus
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A card from elsewhere may hold any info file: an untrusted one is "Unknown origin" and never restored (HEM-51). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TrashInfoParseTest {
    private val kit = TrashTestKit()

    @After
    fun tearDown() = kit.close()

    private fun info(path: String) =
        "[Trash Info]\nPath=$path\nDeletionDate=2026-12-17T08:30:05\nX-Hemisphere-Version=1\n"

    @Test
    fun `a path that is absolute, climbs, has an empty segment or points into Trash is of unknown origin`() {
        UNTRUSTED.forEach { path ->
            assertEquals(path, InfoFile.UnknownOrigin(TrashTestKit.NOW), TrashInfo.parse(info(path)))
        }
        assertEquals(InfoFile.Known(TrashInfo(listOf("a", "b"), TrashTestKit.NOW)), TrashInfo.parse(info("a/b")))
    }

    @Test
    fun `a broken file is of unknown origin, with its date when it has one`() {
        val dated = InfoFile.UnknownOrigin(TrashTestKit.NOW)
        val undated = InfoFile.UnknownOrigin(null)

        assertEquals(undated, TrashInfo.parse(""))
        assertEquals(undated, TrashInfo.parse("Path=a"))
        assertEquals(undated, TrashInfo.parse(info("a").replace("2026-12-17", "yesterday")))
        assertEquals(undated, TrashInfo.parse(info("a").replace("2026-12-17", "+999999999-12-31")))
        assertEquals(dated, TrashInfo.parse(info("a%zz")))
        assertEquals(dated, TrashInfo.parse(info("a").replace("Path=", "Pfad=")))
        assertEquals(dated, TrashInfo.parse(info("a").replace("X-Hemisphere-Version=1\n", "")))
    }

    @Test
    fun `a later version is told apart from a broken file`() =
        assertEquals(InfoFile.LaterVersion, TrashInfo.parse(info("a").replace("Version=1", "Version=2")))

    @Test
    fun `an untrusted item is listed without its origin, and restoring it moves nothing`() =
        runBlocking<Unit> {
            UNTRUSTED.forEachIndexed { n, path -> kit.trashed("untrusted%03d".format(n), "x", info(path)) }
            kit.trashed("brokenfile01", "x", "nonsense")
            kit.trashed("faryear00001", "x", info("a").replace("2026-12-17", "+999999999-12-31"))
            kit.scan.onMount(kit.root.volume)

            val items = kit.repository.observe().first()

            assertEquals(UNTRUSTED.size + 2, items.size)
            items.forEach { assertNull(it.origin) }
            assertEquals(JobStatus.Failed, kit.run(TrashRequests.restore(items)))
            assertEquals(items.size, kit.lastJobRecords().count { it.detail == RestoreJobRunner.UNKNOWN_ORIGIN })
            items.forEach { assertEquals(listOf("x"), kit.names(it.place)) }
            assertEquals(listOf(".Trash-hemisphere"), kit.names(kit.root))
        }

    @Test
    fun `an item that holds several entries, none with its name, is of unknown origin`() =
        runBlocking<Unit> {
            kit.trashed("othername001", "x", info("a/b"))
            kit.file(kit.trash.idFolder("othername001").child("y"))
            kit.scan.onMount(kit.root.volume)

            val item =
                kit.repository
                    .observe()
                    .first()
                    .single()

            assertNull(item.origin)
            assertEquals(JobStatus.Failed, kit.run(TrashRequests.restore(listOf(item))))
            assertEquals(listOf("x", "y"), kit.names(item.place))
        }

    private companion object {
        val UNTRUSTED =
            listOf(
                "/abs",
                "a/../b",
                "a//b",
                ".Trash-hemisphere/x",
                ".TRASH-Hemisphere/files/x",
                "..",
                "%2E%2E/x",
                "..%2Fx",
                "a/./b",
                "a/",
                "",
                "a/.hemisphere-part-1-1",
                "a%00",
            )
    }
}
