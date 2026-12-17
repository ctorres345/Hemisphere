package io.github.ctorres345.hemisphere.core.jobs.rename

import io.github.ctorres345.hemisphere.core.jobs.id
import io.github.ctorres345.hemisphere.core.jobs.rename.RenameTestKit.Companion.DATA
import io.github.ctorres345.hemisphere.core.model.JobStatus
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A case-only rename goes through `.hemisphere-rename-<job>` on a case-insensitive volume (HEM-17). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CaseRenameTest {
    private var kit = RenameTestKit(caseInsensitive = true)

    @After
    fun tearDown() = kit.close()

    @Test
    fun `a dot txt to A dot txt works on a case-insensitive volume that ignores case-only renames`() =
        runBlocking<Unit> {
            kit.memory.putFile(kit.root.child("a.txt"), DATA)

            val id = kit.queue.enqueue(kit.rename(kit.root.child("a.txt"), "A.txt")).id()

            assertEquals(JobStatus.Done, kit.awaitEnd(id))
            assertEquals(listOf("A.txt"), kit.names())
            assertArrayEquals(DATA, kit.memory.bytesOf(kit.root.child("A.txt")))
            assertEquals(2, kit.provider.renames)
            assertEquals(null, kit.jobs.row(id).tempPath)
            assertEquals("a.txt", kit.records(id).single().detail)
        }

    @Test
    fun `a rename that only changes case is one plain rename on a case-sensitive volume`() =
        runBlocking<Unit> {
            kit.close()
            kit = RenameTestKit(caseInsensitive = false)
            kit.memory.putFile(kit.root.child("a.txt"), DATA)

            val id = kit.queue.enqueue(kit.rename(kit.root.child("a.txt"), "A.txt")).id()

            assertEquals(JobStatus.Done, kit.awaitEnd(id))
            assertEquals(listOf("A.txt"), kit.names())
            assertEquals(1, kit.provider.renames)
        }

    @Test
    fun `a failed second step puts the old name back`() =
        runBlocking<Unit> {
            kit.memory.putFile(kit.root.child("a.txt"), DATA)
            kit.provider.failRenamesTo += "A.txt"

            val id = kit.queue.enqueue(kit.rename(kit.root.child("a.txt"), "A.txt")).id()

            assertEquals(JobStatus.Failed, kit.awaitEnd(id))
            assertEquals(listOf("a.txt"), kit.names())
        }
}
