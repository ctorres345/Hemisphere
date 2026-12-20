package io.github.ctorres345.hemisphere.core.jobs.copy

import io.github.ctorres345.hemisphere.core.jobs.copy.CopyTestKit.Companion.bytes
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyTestKit.Companion.copyRequest
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyTestKit.Companion.dst
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyTestKit.Companion.root
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyTestKit.Companion.src
import io.github.ctorres345.hemisphere.core.model.JobProgress
import io.github.ctorres345.hemisphere.core.model.JobStatus
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The counting pass fills the totals beside the copy and never holds it back (HEM-45). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CopyCountingTest {
    private val kit = CopyTestKit()

    @After
    fun tearDown() = kit.close()

    @Test
    fun `totals reach the job state while bytes are already moving`() =
        runBlocking<Unit> {
            kit.memory.putFile(src.child("a.bin"), bytes(400))
            kit.memory.putFile(src.child("sub").child("b.bin"), bytes(50))
            kit.memory.putFile(src.child(".hemisphere-part-9-1"), bytes(30))
            kit.memory.addFolder(dst)
            val seen = mutableListOf<JobProgress>()
            kit.provider.beforeFlush = {
                val progress = kit.state().progress
                synchronized(seen) { seen += progress }
                if (progress.bytesTotal == null) Thread.sleep(20)
            }

            val (_, status) = kit.copyAndWait(copyRequest(src))

            assertEquals(JobStatus.Done, status)
            val counted = seen.first { it.bytesTotal != null }
            assertEquals(2L to 450L, counted.itemsTotal to counted.bytesTotal)
            assertTrue("$counted", counted.bytesDone in 1 until 400)
            assertEquals(JobProgress(2, 2, 450, 450), kit.state().progress)
        }

    @Test
    fun `a count that never ends holds back neither the first byte nor the end`() =
        runBlocking<Unit> {
            kit.memory.putFile(root.child("a.bin"), bytes(40))
            kit.memory.putFile(root.child("b.bin"), bytes(40, seed = 2))
            kit.memory.addFolder(dst)
            val gate = ReadGate(after = 4).also { kit.provider.gate = it }
            val counting = kit.provider.holdCountAt(root.child("b.bin"))
            val id = kit.enqueue(copyRequest(root.child("a.bin"), root.child("b.bin")))
            gate.reached.await()
            counting.reached.await()
            assertEquals(4L, kit.state().progress.bytesDone)
            gate.release()

            assertEquals(JobStatus.Done, kit.awaitEnd(id))
            assertArrayEquals(bytes(40, seed = 2), kit.memory.bytesOf(dst.child("b.bin")))
            assertNull(kit.state().progress.bytesTotal)
        }

    @Test
    fun `a resumed job counts what earlier runs finished and what is left`() =
        runBlocking<Unit> {
            kit.memory.putFile(src.child("a.bin"), bytes(100))
            kit.memory.putFile(src.child("b.bin"), bytes(400))
            kit.memory.putFile(dst.child("src").child("a.bin"), bytes(100))
            val id = kit.jobs.saved(copyRequest(src), JobStatus.Paused)
            kit.jobs.database.openHelper.writableDatabase.execSQL(
                "UPDATE jobs SET cursor_last_item = '0/src/a.bin', items_done = 1, bytes_done = 100 " +
                    "WHERE id = ${id.value}",
            )
            kit.slowUntilCounted()

            kit.queue.resume(id)

            assertEquals(JobStatus.Done, kit.awaitEnd(id))
            assertEquals(JobProgress(2, 2, 500, 500), kit.state().progress)
        }
}
