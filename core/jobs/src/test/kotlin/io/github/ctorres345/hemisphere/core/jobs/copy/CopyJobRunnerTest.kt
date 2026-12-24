package io.github.ctorres345.hemisphere.core.jobs.copy

import io.github.ctorres345.hemisphere.core.fs.testing.FsCall
import io.github.ctorres345.hemisphere.core.fs.testing.StreamFault
import io.github.ctorres345.hemisphere.core.jobs.awaitStatus
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyTestKit.Companion.OLD
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyTestKit.Companion.bytes
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyTestKit.Companion.copyRequest
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyTestKit.Companion.dst
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyTestKit.Companion.root
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyTestKit.Companion.src
import io.github.ctorres345.hemisphere.core.jobs.failure
import io.github.ctorres345.hemisphere.core.jobs.onlyJob
import io.github.ctorres345.hemisphere.core.model.Capabilities
import io.github.ctorres345.hemisphere.core.model.ConflictChoice
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.JobStatus
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.model.encode
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A copy job copies trees byte for byte, records failures and goes on (HEM-44). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CopyJobRunnerTest {
    private val kit = CopyTestKit()

    @After
    fun tearDown() = kit.close()

    @Test
    fun `a tree of folders and files copies byte for byte`() =
        runBlocking<Unit> {
            val files =
                mapOf(
                    listOf("a.bin") to bytes(37),
                    listOf("empty.txt") to ByteArray(0),
                    listOf("sub", "b.bin") to bytes(9, seed = 3),
                    listOf("sub", "deeper", "c.bin") to bytes(64, seed = 5),
                )
            files.forEach { (segments, data) ->
                kit.memory.putFile(segments.fold(src) { p, s -> p.child(s) }, data, OLD)
            }
            kit.memory.addFolder(src.child("sub").child("void"))
            kit.memory.addFolder(dst)

            val (id, status) = kit.copyAndWait(copyRequest(src))

            assertEquals(JobStatus.Done, status)
            files.forEach { (segments, data) ->
                val copied = segments.fold(dst.child("src")) { p, s -> p.child(s) }
                assertArrayEquals(segments.joinToString("/"), data, kit.memory.bytesOf(copied))
                assertEquals(OLD, kit.entry(copied)?.modified)
            }
            assertEquals(listOf<String>(), kit.names(dst.child("src").child("sub").child("void")))
            assertEquals(listOf("a.bin", "empty.txt", "sub"), kit.names(dst.child("src")))
            assertEquals(emptyList<Any>(), kit.records(id))
            assertEquals(
                4L,
                kit.queue
                    .observe()
                    .value
                    .single()
                    .progress.itemsDone,
            )
        }

    @Test
    fun `several roots land side by side and a single file root copies`() =
        runBlocking<Unit> {
            kit.memory.putFile(root.child("one.bin"), bytes(5))
            kit.memory.putFile(root.child("two").child("x.bin"), bytes(6))
            kit.memory.addFolder(dst)

            val (_, status) = kit.copyAndWait(copyRequest(root.child("one.bin"), root.child("two")))

            assertEquals(JobStatus.Done, status)
            assertArrayEquals(bytes(5), kit.memory.bytesOf(dst.child("one.bin")))
            assertArrayEquals(bytes(6), kit.memory.bytesOf(dst.child("two").child("x.bin")))
        }

    @Test
    fun `the app's own entries are not copied and an existing folder is merged into`() =
        runBlocking<Unit> {
            kit.memory.putFile(src.child("keep.bin"), bytes(3))
            kit.memory.putFile(src.child(".hemisphere-part-9-1"), bytes(3))
            kit.memory.putFile(src.child(".Trash-hemisphere").child("x"), bytes(3))
            kit.memory.putFile(dst.child("src").child("already.bin"), bytes(2))

            val (_, status) = kit.copyAndWait(copyRequest(src))

            assertEquals(JobStatus.Done, status)
            assertEquals(listOf("already.bin", "keep.bin"), kit.names(dst.child("src")))
        }

    @Test
    fun `a skipped name is recorded and the rest still copies`() =
        runBlocking<Unit> {
            kit.memory.putFile(src.child("a.bin"), bytes(4))
            kit.memory.putFile(src.child("b.bin"), bytes(4, seed = 2))
            kit.memory.putFile(dst.child("src").child("a.bin"), bytes(1))

            val (id, status) = kit.copyAndWait(copyRequest(src), ConflictChoice.Skip)

            assertEquals(JobStatus.Done, status)
            assertArrayEquals(bytes(1), kit.memory.bytesOf(dst.child("src").child("a.bin")))
            assertArrayEquals(bytes(4, seed = 2), kit.memory.bytesOf(dst.child("src").child("b.bin")))
            val skip = kit.records(id).single()
            assertEquals("Skip" to src.child("a.bin").encode(), skip.type to skip.path)
            assertEquals(listOf("a.bin", "b.bin"), kit.names(dst.child("src")))
        }

    @Test
    fun `the job fails when nothing could be copied`() =
        runBlocking<Unit> {
            kit.memory.putFile(src.child("a.bin"), bytes(4))
            kit.memory.addFolder(dst)
            kit.memory.failNext(FsCall.OpenWrite, FsError.ReadOnly)

            val (id, status) = kit.copyAndWait(copyRequest(src.child("a.bin")))

            assertEquals(JobStatus.Failed, status)
            assertEquals(
                "Nothing could be copied: ReadOnly",
                kit.queue
                    .observe()
                    .value
                    .single()
                    .error,
            )
            assertEquals(1, kit.records(id).size)
        }

    @Test
    fun `a folder whose every file fails says how many and why, also after a restart`() =
        runBlocking<Unit> {
            kit.memory.putFile(src.child("a.bin"), bytes(4))
            kit.memory.addFolder(dst.child("src"))
            kit.memory.failNext(FsCall.OpenWrite, FsError.ReadOnly)

            val (id, status) = kit.copyAndWait(copyRequest(src))

            assertEquals(JobStatus.Done, status)
            val restarted = kit.jobs.queue()
            restarted.awaitStatus(id, JobStatus.Done)
            listOf(kit.state(), restarted.onlyJob()).forEach {
                assertEquals(1, it.itemsFailed)
                assertEquals(FsError.ReadOnly, it.failure)
            }
        }

    @Test
    fun `an empty folder copies and the job is done`() =
        runBlocking<Unit> {
            kit.memory.addFolder(src)
            kit.memory.addFolder(dst)

            val (_, status) = kit.copyAndWait(copyRequest(src))

            assertEquals(JobStatus.Done, status)
            assertEquals(listOf("src"), kit.names(dst))
        }

    @Test
    fun `a missing destination volume pauses the job`() =
        runBlocking<Unit> {
            kit.memory.putFile(src.child("a.bin"), bytes(4))
            val elsewhere = FsPath.root(VolumeId("gone"))

            val id = kit.enqueue(copyRequest(src, to = elsewhere))

            kit.awaitStatus(id, JobStatus.Paused)
            assertEquals(
                "VolumeUnavailable",
                kit.queue
                    .observe()
                    .value
                    .single()
                    .error,
            )
        }

    @Test
    fun `without setTimes the copy keeps the time it was written`() =
        runBlocking<Unit> {
            kit.memory.capabilities = kit.memory.capabilities.copy(setTimes = false)
            kit.memory.putFile(src.child("a.bin"), bytes(4), OLD)
            kit.memory.addFolder(dst)

            kit.copyAndWait(copyRequest(src.child("a.bin")))

            assertNotEquals(OLD, kit.entry(dst.child("a.bin"))?.modified)
            assertEquals(0, kit.memory.callCount(FsCall.SetTimes))
        }

    @Test
    fun `a write that fails is recorded and leaves no temp file`() =
        runBlocking<Unit> {
            kit.memory.putFile(src.child("a.bin"), bytes(4))
            kit.memory.putFile(src.child("b.bin"), bytes(4))
            kit.memory.addFolder(dst.child("src"))
            kit.memory.failNextStream(StreamFault.Write)

            val (id, status) = kit.copyAndWait(copyRequest(src))

            assertEquals(JobStatus.Done, status)
            assertEquals(listOf("b.bin"), kit.names(dst.child("src")))
            assertEquals("I/O error", kit.records(id).single().detail)
            assertEquals(1 to "I/O error", kit.state().let { it.itemsFailed to it.error })
            assertNull(kit.memory.bytesOf(dst.child("src").child("a.bin")))
        }

    @Test
    fun `positions sort by code point and folders come before their contents`() {
        val names = listOf("b", "B", "a b", "é", "a", "😀", "z")
        val sorted = names.sortedWith { x, y -> compareCodePoints(x, y) }
        assertEquals(listOf("B", "a", "a b", "b", "z", "é", "😀"), sorted)

        val folder = WalkPosition(0, listOf("a"))
        val inside = folder.child("z")
        val sibling = WalkPosition(0, listOf("a b"))
        assertEquals(listOf(folder, inside, sibling), listOf(sibling, inside, folder).sorted())
        assertEquals(true, folder.holds(inside))
        assertEquals(false, folder.holds(folder))
        assertEquals(inside, WalkPosition.decode(inside.encode()))
        assertNull(WalkPosition.decode("x/a"))
        assertNull(WalkPosition.decode(null))
    }

    @Test
    fun `no capabilities still copies`() =
        runBlocking<Unit> {
            kit.memory.capabilities = Capabilities.NONE
            kit.memory.putFile(src.child("a.bin"), bytes(20))
            kit.memory.addFolder(dst)

            val (_, status) = kit.copyAndWait(copyRequest(src))

            assertEquals(JobStatus.Done, status)
            assertArrayEquals(bytes(20), kit.memory.bytesOf(dst.child("src").child("a.bin")))
        }
}
