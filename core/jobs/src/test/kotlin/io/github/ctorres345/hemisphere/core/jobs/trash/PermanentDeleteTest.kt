package io.github.ctorres345.hemisphere.core.jobs.trash

import io.github.ctorres345.hemisphere.core.jobs.RecordType
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobRequest
import io.github.ctorres345.hemisphere.core.model.JobStatus
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The link half of the rule is the provider's: `LocalProviderTest` deletes a link and keeps its target. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PermanentDeleteTest {
    private val kit = TrashTestKit()

    @After
    fun tearDown() = kit.close()

    @Test
    fun `permanent delete refuses the volume root`() =
        runBlocking<Unit> {
            kit.file(kit.root.child("keep.txt"))

            assertEquals(JobStatus.Failed, kit.run(JobRequest(JobKind.Delete, listOf(kit.root))))

            assertTrue(kit.exists(kit.root.child("keep.txt")))
            assertTrue(kit.provider.log.none { it.startsWith("delete") })
        }

    @Test
    fun `permanent delete refuses the Trash folder, and deletes the rest for good`() =
        runBlocking<Unit> {
            kit.support.hasTrash(kit.root.volume)
            val folder = kit.root.child("Old")
            kit.folder(folder)
            kit.file(folder.child("a.txt"))

            assertEquals(
                JobStatus.Done,
                kit.run(JobRequest(JobKind.Delete, listOf(kit.trash.folder, folder, kit.root.child("gone")))),
            )

            assertTrue(kit.exists(kit.trash.folder))
            assertFalse(kit.exists(folder))
            assertEquals(listOf(RecordType.Failure.name), kit.lastJobRecords().map { it.type })
        }
}
