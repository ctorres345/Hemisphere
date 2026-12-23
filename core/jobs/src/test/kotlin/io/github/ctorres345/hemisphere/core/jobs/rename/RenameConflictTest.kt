package io.github.ctorres345.hemisphere.core.jobs.rename

import io.github.ctorres345.hemisphere.core.jobs.RecordType
import io.github.ctorres345.hemisphere.core.jobs.answer
import io.github.ctorres345.hemisphere.core.jobs.awaitConflict
import io.github.ctorres345.hemisphere.core.jobs.awaitStatus
import io.github.ctorres345.hemisphere.core.jobs.id
import io.github.ctorres345.hemisphere.core.jobs.rename.RenameTestKit.Companion.DATA
import io.github.ctorres345.hemisphere.core.model.ConflictChoice.KeepBoth
import io.github.ctorres345.hemisphere.core.model.ConflictChoice.Replace
import io.github.ctorres345.hemisphere.core.model.ConflictChoice.Skip
import io.github.ctorres345.hemisphere.core.model.JobStatus
import io.github.ctorres345.hemisphere.core.model.encode
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A rename onto a taken name offers Skip and Keep both, never Replace (HEM-48). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RenameConflictTest {
    private val kit = RenameTestKit()
    private val a = kit.root.child("a.txt")
    private val b = kit.root.child("b.txt")

    @After
    fun tearDown() = kit.close()

    @Test
    fun `Skip changes nothing and is recorded`() =
        runBlocking<Unit> {
            seed()
            val id = kit.queue.enqueue(kit.rename(a, "b.txt")).id()
            val asked = kit.queue.awaitConflict(id)

            assertEquals(setOf(Skip, KeepBoth), asked.details.choices)
            assertFalse(kit.queue.resolve(id, asked.id, Replace, applyToAll = false))
            kit.queue.answer(id, Skip)

            assertEquals(JobStatus.Done, kit.awaitEnd(id))
            assertEquals(listOf("a.txt", "b.txt"), kit.names())
            assertArrayEquals(OTHER, kit.memory.bytesOf(b))
            val record = kit.records(id).single()
            assertEquals(RecordType.Skip.name to a.encode(), record.type to record.path)
        }

    @Test
    fun `Keep both takes the next free name, and Undo knows it`() =
        runBlocking<Unit> {
            seed()
            kit.memory.putFile(kit.root.child("b (2).txt"), OTHER)
            val id = kit.queue.enqueue(kit.rename(a, "b.txt")).id()

            assertEquals("b (3).txt", kit.queue.answer(id, KeepBoth).keepBothName)

            assertEquals(JobStatus.Done, kit.awaitEnd(id))
            assertEquals(listOf("b (2).txt", "b (3).txt", "b.txt"), kit.names())
            assertArrayEquals(DATA, kit.memory.bytesOf(kit.root.child("b (3).txt")))
            val undo = kit.records(id).single()
            assertEquals(kit.root.child("b (3).txt").encode() to "a.txt", undo.path to undo.detail)
        }

    @Test
    fun `a folder onto another folder's name asks too, as a rename never merges`() =
        runBlocking<Unit> {
            val games = kit.root.child("Games")
            val roms = kit.root.child("ROMs")
            kit.memory.putFile(games.child("a.txt"), DATA)
            kit.memory.putFile(roms.child("b.txt"), OTHER)
            val id = kit.queue.enqueue(kit.rename(games, "ROMs")).id()

            assertEquals(setOf(Skip, KeepBoth), kit.queue.answer(id, KeepBoth).choices)

            assertEquals(JobStatus.Done, kit.awaitEnd(id))
            assertEquals(listOf("ROMs", "ROMs (2)"), kit.names())
            assertEquals(listOf("a.txt"), kit.names(kit.root.child("ROMs (2)")))
            assertEquals(listOf("b.txt"), kit.names(roms))
        }

    @Test
    fun `other jobs on the volume run while a rename waits`() =
        runBlocking<Unit> {
            seed()
            kit.memory.putFile(kit.root.child("c.txt"), DATA)
            val waiting = kit.queue.enqueue(kit.rename(a, "b.txt")).id()
            kit.queue.awaitConflict(waiting)

            val other = kit.queue.enqueue(kit.rename(kit.root.child("c.txt"), "d.txt")).id()

            kit.queue.awaitStatus(other, JobStatus.Done)
            kit.queue.awaitStatus(waiting, JobStatus.WaitingForConflict)
            kit.queue.answer(waiting, Skip)
            assertEquals(JobStatus.Done, kit.awaitEnd(waiting))
        }

    private fun seed() {
        kit.memory.putFile(a, DATA)
        kit.memory.putFile(b, OTHER)
    }

    private companion object {
        val OTHER = byteArrayOf(9)
    }
}
