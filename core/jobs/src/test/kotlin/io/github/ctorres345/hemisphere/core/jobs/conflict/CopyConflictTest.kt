package io.github.ctorres345.hemisphere.core.jobs.conflict

import io.github.ctorres345.hemisphere.core.fs.testing.FsCall
import io.github.ctorres345.hemisphere.core.jobs.JobCursor
import io.github.ctorres345.hemisphere.core.jobs.RecordType
import io.github.ctorres345.hemisphere.core.jobs.answer
import io.github.ctorres345.hemisphere.core.jobs.awaitConflict
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyTestKit
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyTestKit.Companion.bytes
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyTestKit.Companion.copyRequest
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyTestKit.Companion.dst
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyTestKit.Companion.root
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyTestKit.Companion.src
import io.github.ctorres345.hemisphere.core.jobs.db.savedCursor
import io.github.ctorres345.hemisphere.core.jobs.trash.TrashFolder
import io.github.ctorres345.hemisphere.core.jobs.waitFor
import io.github.ctorres345.hemisphere.core.model.ConflictChoice
import io.github.ctorres345.hemisphere.core.model.ConflictChoice.KeepBoth
import io.github.ctorres345.hemisphere.core.model.ConflictChoice.Replace
import io.github.ctorres345.hemisphere.core.model.ConflictChoice.Skip
import io.github.ctorres345.hemisphere.core.model.ConflictId
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.JobId
import io.github.ctorres345.hemisphere.core.model.JobStatus
import io.github.ctorres345.hemisphere.core.model.VolumeLimits
import io.github.ctorres345.hemisphere.core.model.encode
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A copy onto a taken name waits for the user's answer (HEM-48). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CopyConflictTest {
    private val kits = mutableListOf<CopyTestKit>()
    private val kit = kit()

    @After
    fun tearDown() = kits.forEach { it.close() }

    @Test
    fun `the job waits with what the sheet needs to show, and Skip leaves both files alone`() =
        runBlocking<Unit> {
            kit.memory.putFile(src.child("a.txt"), bytes(9), CopyTestKit.OLD)
            kit.memory.putFile(dst.child("a.txt"), bytes(5, seed = 2), CopyTestKit.NOW)
            val id = kit.enqueue(copyRequest(src.child("a.txt")))

            val asked = kit.queue.awaitConflict(id)

            assertEquals(JobStatus.WaitingForConflict.name, kit.jobs.row(id).status)
            assertEquals(src.child("a.txt") to dst.child("a.txt"), asked.details.source to asked.details.target)
            assertEquals(9L to CopyTestKit.OLD, asked.details.incoming.let { it.size to it.modified })
            assertEquals(5L to CopyTestKit.NOW, asked.details.existing?.let { it.size to it.modified })
            assertEquals(ConflictChoice.entries.toSet(), asked.details.choices)

            assertTrue(kit.queue.resolve(id, asked.id, Skip, applyToAll = false))

            assertEquals(JobStatus.Done, kit.awaitEnd(id))
            assertNull(kit.state().conflict)
            assertArrayEquals(bytes(5, seed = 2), kit.memory.bytesOf(dst.child("a.txt")))
            val record = kit.records(id).single()
            assertEquals(RecordType.Skip.name to src.child("a.txt").encode(), record.type to record.path)
            assertEquals(listOf("a.txt"), kit.names(dst))
        }

    @Test
    fun `Keep both numbers the copy by the one naming rule`() =
        runBlocking<Unit> {
            val names = listOf("a.txt", ".bashrc", "archive.tar.gz")
            names.forEach {
                kit.memory.putFile(src.child(it), bytes(9))
                kit.memory.putFile(dst.child(it), bytes(5))
            }
            kit.memory.putFile(dst.child("a (2).txt"), bytes(1))

            val (_, status) = kit.copyAndWait(copyRequest(*names.map { src.child(it) }.toTypedArray()), KeepBoth)

            assertEquals(JobStatus.Done, status)
            val copies = listOf("a (3).txt", ".bashrc (2)", "archive.tar (2).gz")
            assertEquals((names + copies + "a (2).txt").sorted(), kit.names(dst))
            copies.forEach { assertArrayEquals(it, bytes(9), kit.memory.bytesOf(dst.child(it))) }
            names.forEach { assertArrayEquals(it, bytes(5), kit.memory.bytesOf(dst.child(it))) }
        }

    @Test
    fun `a folder onto a file offers no Replace, and Keep both puts everything inside the numbered folder`() =
        runBlocking<Unit> {
            kit.memory.putFile(src.child("Folder").child("sub").child("a.txt"), bytes(9))
            kit.memory.putFile(dst.child("Folder"), bytes(5))
            val id = kit.enqueue(copyRequest(src.child("Folder")))

            val asked = kit.queue.answer(id, KeepBoth)

            assertEquals(Entry.Kind.Folder to Entry.Kind.File, asked.incoming.kind to asked.existing?.kind)
            assertEquals(setOf(Skip, KeepBoth), asked.choices)
            assertEquals("Folder (2)", asked.keepBothName)
            assertEquals(JobStatus.Done, kit.awaitEnd(id))
            assertEquals(listOf("Folder", "Folder (2)"), kit.names(dst))
            assertEquals(listOf("a.txt"), kit.names(dst.child("Folder (2)").child("sub")))
            assertArrayEquals(bytes(5), kit.memory.bytesOf(dst.child("Folder")))
        }

    @Test
    fun `a file onto a folder offers only Skip and Keep both, and a Replace answer is refused`() =
        runBlocking<Unit> {
            kit.memory.putFile(src.child("a"), bytes(9))
            kit.memory.putFile(dst.child("a").child("inside.txt"), bytes(5))
            val id = kit.enqueue(copyRequest(src.child("a")))
            val asked = kit.queue.awaitConflict(id)

            assertEquals(setOf(Skip, KeepBoth), asked.details.choices)
            assertFalse(kit.queue.resolve(id, asked.id, Replace, applyToAll = false))
            assertEquals(JobStatus.WaitingForConflict, kit.state().status)

            kit.queue.answer(id, KeepBoth)
            assertEquals(JobStatus.Done, kit.awaitEnd(id))
            assertEquals(listOf("a", "a (2)"), kit.names(dst))
            assertEquals(listOf("inside.txt"), kit.names(dst.child("a")))
        }

    @Test
    fun `entries copied into their own folder are kept beside themselves without asking`() =
        runBlocking<Unit> {
            kit.memory.putFile(src.child("a.txt"), bytes(9))
            kit.memory.putFile(src.child("a (2).txt"), bytes(5))
            kit.memory.putFile(src.child("Folder").child("b.txt"), bytes(9))
            val id = kit.enqueue(copyRequest(src.child("a.txt"), src.child("Folder"), to = src))

            assertEquals(JobStatus.Done, kit.awaitEnd(id))

            assertEquals(listOf("Folder", "Folder (2)", "a (2).txt", "a (3).txt", "a.txt"), kit.names(src))
            assertEquals(listOf("b.txt"), kit.names(src.child("Folder (2)")))
            assertArrayEquals(bytes(9), kit.memory.bytesOf(src.child("a (3).txt")))
        }

    @Test
    fun `apply to all answers the later conflicts without waiting`() =
        runBlocking<Unit> {
            listOf("a", "b", "c").forEach {
                kit.memory.putFile(src.child(it), bytes(9))
                kit.memory.putFile(dst.child("src").child(it), bytes(5))
            }
            val id = kit.enqueue(copyRequest(src))

            kit.queue.answer(id, Skip)
            kit.queue.answer(id, Replace, applyToAll = true)

            assertEquals(JobStatus.Done, kit.awaitEnd(id))
            assertEquals(
                listOf("Skip", "Replace", "UndoStep", "Replace", "UndoStep"),
                kit.records(id).map { it.type },
            )
            assertArrayEquals(bytes(5), kit.memory.bytesOf(dst.child("src").child("a")))
            assertArrayEquals(bytes(9), kit.memory.bytesOf(dst.child("src").child("b")))
            assertArrayEquals(bytes(9), kit.memory.bytesOf(dst.child("src").child("c")))
        }

    @Test
    fun `apply to all Replace still asks where Replace is not offered`() =
        runBlocking<Unit> {
            kit.memory.putFile(src.child("a"), bytes(9))
            kit.memory.putFile(src.child("b"), bytes(9))
            kit.memory.putFile(dst.child("a"), bytes(5))
            kit.memory.addFolder(dst.child("b"))
            val id = kit.enqueue(copyRequest(src.child("a"), src.child("b")))

            kit.queue.answer(id, Replace, applyToAll = true)
            assertEquals(dst.child("b"), kit.queue.answer(id, Skip).target)

            assertEquals(JobStatus.Done, kit.awaitEnd(id))
            assertEquals(listOf("Replace", "UndoStep", "Skip"), kit.records(id).map { it.type })
        }

    @Test
    fun `a name in another case is a conflict on a volume that ignores case`() =
        runBlocking<Unit> {
            val fat = kit(VolumeLimits.EXFAT)
            fat.memory.putFile(src.child("A.txt"), bytes(9))
            fat.memory.putFile(dst.child("a.TXT"), bytes(5))
            fat.memory.putFile(dst.child("a (2).txt"), bytes(1))

            val (_, status) = fat.copyAndWait(copyRequest(src.child("A.txt")), KeepBoth)

            assertEquals(JobStatus.Done, status)
            assertEquals(listOf("A (3).txt", "a (2).txt", "a.TXT"), fat.names(dst))
        }

    @Test
    fun `a name taken while the file was copied is asked about, and the copy is not made again`() =
        runBlocking<Unit> {
            kit.memory.putFile(src.child("a.txt"), bytes(20))
            kit.memory.addFolder(dst)
            kit.provider.beforeRename = { kit.memory.putFile(dst.child("a.txt"), bytes(5)) }
            val id = kit.enqueue(copyRequest(src.child("a.txt")))

            kit.queue.answer(id, KeepBoth)

            assertEquals(JobStatus.Done, kit.awaitEnd(id))
            assertEquals(listOf("a (2).txt", "a.txt"), kit.names(dst))
            assertArrayEquals(bytes(20), kit.memory.bytesOf(dst.child("a (2).txt")))
            assertArrayEquals(bytes(5), kit.memory.bytesOf(dst.child("a.txt")))
            assertEquals("no byte was copied twice", 1, kit.provider.readOffsets.count { it < 20 })
        }

    @Test
    fun `cancelling a job that waits after its copy was written leaves no temp file`() =
        runBlocking<Unit> {
            kit.memory.putFile(src.child("a.txt"), bytes(20))
            kit.memory.addFolder(dst)
            kit.provider.beforeRename = { kit.memory.putFile(dst.child("a.txt"), bytes(5)) }
            val id = kit.enqueue(copyRequest(src.child("a.txt")))
            kit.queue.awaitConflict(id)

            kit.queue.cancel(id)

            assertEquals(JobStatus.Cancelled, kit.awaitEnd(id))
            kit.jobs.waitFor { kit.names(dst) == listOf("a.txt") }
            assertArrayEquals(bytes(5), kit.memory.bytesOf(dst.child("a.txt")))
        }

    @Test
    fun `an answer to a question that is over changes nothing`() =
        runBlocking<Unit> {
            listOf("a", "b").forEach {
                kit.memory.putFile(src.child(it), bytes(9))
                kit.memory.putFile(dst.child(it), bytes(5))
            }
            val id = kit.enqueue(copyRequest(src.child("a"), src.child("b")))
            val first = kit.queue.awaitConflict(id)
            assertTrue(kit.queue.resolve(id, first.id, Skip, applyToAll = false))
            val second = kit.queue.awaitConflict(id)

            assertFalse(kit.queue.resolve(id, first.id, Replace, applyToAll = true))
            assertFalse(kit.queue.resolve(id, ConflictId(999), Replace, applyToAll = true))
            assertFalse(kit.queue.resolve(JobId(999), second.id, Replace, applyToAll = true))
            assertEquals(second, kit.state().conflict)

            assertTrue(kit.queue.resolve(id, second.id, Skip, applyToAll = false))
            assertEquals(JobStatus.Done, kit.awaitEnd(id))
            assertFalse(kit.queue.resolve(id, second.id, Replace, applyToAll = true))
            assertArrayEquals(bytes(5), kit.memory.bytesOf(dst.child("b")))
        }

    @Test
    fun `the place under a kept name is saved before the file gets it, so a crash leaves no second copy`() =
        runBlocking<Unit> {
            kit.memory.putFile(src.child("a.txt"), bytes(3))
            kit.memory.putFile(dst.child("a.txt"), bytes(5))
            var saved: JobCursor? = null
            val id = kit.enqueue(copyRequest(src.child("a.txt")))
            kit.provider.beforeRename = { saved = kit.jobs.row(id).savedCursor() }

            kit.queue.answer(id, KeepBoth)

            assertEquals(JobStatus.Done, kit.awaitEnd(id))
            assertEquals(dst.child("a (2).txt"), saved?.target)
            assertEquals("0/a.txt", saved?.currentItem)
        }

    @Test
    fun `the question names the file that is there, and Replace trashes it under its own name`() =
        runBlocking<Unit> {
            val fat = kit(VolumeLimits.EXFAT)
            fat.memory.putFile(src.child("A.txt"), bytes(9))
            fat.memory.putFile(dst.child("a.TXT"), bytes(5))
            val id = fat.enqueue(copyRequest(src.child("A.txt")))

            assertEquals(
                "a.TXT",
                fat.queue
                    .answer(id, Replace)
                    .target.name,
            )

            assertEquals(JobStatus.Done, fat.awaitEnd(id))
            assertEquals(listOf("A.txt"), fat.names(dst))
            val trashId =
                fat
                    .records(id)
                    .first()
                    .detail
                    .orEmpty()
            assertEquals(listOf("a.TXT"), fat.names(TrashFolder(fat.memory, root).idFolder(trashId)))
        }

    @Test
    fun `a folder kept under a number never goes into a folder that took it while the user decided`() =
        runBlocking<Unit> {
            kit.memory.putFile(src.child("Pack").child("a.txt"), bytes(9))
            kit.memory.putFile(dst.child("Pack"), bytes(5))
            val id = kit.enqueue(copyRequest(src.child("Pack")))
            kit.queue.awaitConflict(id)
            kit.memory.putFile(dst.child("Pack (2)").child("other.txt"), bytes(3))

            kit.queue.answer(id, KeepBoth)

            assertEquals(JobStatus.Done, kit.awaitEnd(id))
            assertEquals(listOf("other.txt"), kit.names(dst.child("Pack (2)")))
            assertEquals(listOf("a.txt"), kit.names(dst.child("Pack (3)")))
        }

    @Test
    fun `a name this job wrote itself is asked about before any byte, also on a volume addressed by ids`() =
        runBlocking<Unit> {
            val saf = CopyTestKit(idAddressed = true).also { kits += it }
            val top = FsPath.root(root.volume, idAddressed = true)
            val sources = listOf("x", "y").map { top.child(it).child("a.txt") }
            sources.forEach { saf.memory.putFile(it, bytes(9)) }
            saf.memory.addFolder(top.child("dst"))
            val folder = top.child("dst", checkNotNull(saf.entry(top.child("dst"))?.ref))
            val id = saf.enqueue(copyRequest(*sources.toTypedArray(), to = folder))

            saf.queue.awaitConflict(id)

            assertEquals("no temp file was written", listOf("a.txt"), saf.names(folder))
            saf.queue.answer(id, Skip)
            assertEquals(JobStatus.Done, saf.awaitEnd(id))
        }

    @Test
    fun `looking for conflicts lists a destination folder once, however many files go there`() =
        runBlocking<Unit> {
            val few = listingsForCopyOf(files = 2)

            assertEquals(few, listingsForCopyOf(files = 40))
        }

    private suspend fun listingsForCopyOf(files: Int): Int {
        val kit = kit()
        repeat(files) {
            kit.memory.putFile(src.child("f$it"), bytes(3))
            kit.memory.putFile(dst.child("src").child("f$it"), bytes(1))
        }
        assertEquals(JobStatus.Done, kit.copyAndWait(copyRequest(src), KeepBoth).second)
        return kit.memory.callCount(FsCall.List)
    }

    private fun kit(limits: VolumeLimits = VolumeLimits.NONE) = CopyTestKit(limits).also { kits += it }
}
