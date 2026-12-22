package io.github.ctorres345.hemisphere.core.jobs.conflict

import io.github.ctorres345.hemisphere.core.jobs.answer
import io.github.ctorres345.hemisphere.core.jobs.move.MoveTestKit
import io.github.ctorres345.hemisphere.core.jobs.move.MoveTestKit.Companion.bytes
import io.github.ctorres345.hemisphere.core.jobs.move.MoveTestKit.Companion.internal
import io.github.ctorres345.hemisphere.core.jobs.move.MoveTestKit.Companion.moveRequest
import io.github.ctorres345.hemisphere.core.jobs.move.MoveTestKit.Companion.sd
import io.github.ctorres345.hemisphere.core.jobs.move.MoveTestKit.Companion.undo
import io.github.ctorres345.hemisphere.core.model.ConflictChoice.KeepBoth
import io.github.ctorres345.hemisphere.core.model.ConflictChoice.Replace
import io.github.ctorres345.hemisphere.core.model.ConflictChoice.Skip
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.JobStatus
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A move onto a taken name waits for the user's answer, in one volume and across two (HEM-48). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MoveConflictTest {
    private val kit = MoveTestKit()
    private val games = internal.child("Games")

    @After
    fun tearDown() = kit.close()

    @Test
    fun `Keep both moves in one call to the numbered name, and Undo knows both names`() =
        keepBoth(internal.child("a.txt"))

    @Test
    fun `Keep both across volumes copies to the numbered name and removes the source`() = keepBoth(sd.child("a.txt"))

    @Test
    fun `Skip leaves the source where it was`() =
        runBlocking<Unit> {
            listOf(internal.child("a.txt"), sd.child("b.txt")).forEach {
                kit.memory.putFile(it, bytes(9))
                kit.memory.putFile(games.child(it.name.orEmpty()), bytes(5))
            }

            val (id, status) =
                kit.moveAndWait(moveRequest(games, internal.child("a.txt"), sd.child("b.txt")), Skip)

            assertEquals(JobStatus.Done, status)
            assertEquals(listOf("Skip", "Skip"), kit.records(id).map { it.type })
            assertArrayEquals(bytes(9), kit.memory.bytesOf(internal.child("a.txt")))
            assertArrayEquals(bytes(9), kit.memory.bytesOf(sd.child("b.txt")))
            assertArrayEquals(bytes(5), kit.memory.bytesOf(games.child("a.txt")))
        }

    @Test
    fun `a merged folder keeps the source folder that still holds a skipped file`() =
        runBlocking<Unit> {
            val roms = internal.child("ROMs")
            kit.memory.putFile(roms.child("a.bin"), bytes(9))
            kit.memory.putFile(roms.child("b.bin"), bytes(9))
            kit.memory.putFile(games.child("ROMs").child("a.bin"), bytes(5))

            val (id, status) = kit.moveAndWait(moveRequest(games, roms), Skip)

            assertEquals(JobStatus.Done, status)
            assertEquals(listOf("a.bin"), kit.names(roms))
            assertEquals(listOf("a.bin", "b.bin"), kit.names(games.child("ROMs")))
            assertEquals(emptyList<Pair<String, String?>>(), kit.removedFolders(id))
        }

    @Test
    fun `Replace in one volume trashes the old file and moves the new one in one call`() =
        runBlocking<Unit> {
            kit.memory.putFile(internal.child("a.txt"), bytes(9))
            kit.memory.putFile(games.child("a.txt"), bytes(5))

            val (id, status) = kit.moveAndWait(moveRequest(games, internal.child("a.txt")), Replace)

            assertEquals(JobStatus.Done, status)
            assertEquals(listOf("Replace", "UndoStep"), kit.records(id).map { it.type })
            assertArrayEquals(bytes(9), kit.memory.bytesOf(games.child("a.txt")))
            assertNull(kit.entry(internal.child("a.txt")))
            assertEquals(emptyList<Long>(), kit.provider.readOffsets)
        }

    private fun keepBoth(source: FsPath) =
        runBlocking<Unit> {
            kit.memory.putFile(source, bytes(9))
            kit.memory.putFile(games.child("a.txt"), bytes(5))
            val id = kit.enqueue(moveRequest(games, source))

            kit.queue.answer(id, KeepBoth)

            assertEquals(JobStatus.Done, kit.awaitEnd(id))
            assertNull(kit.entry(source))
            assertArrayEquals(bytes(9), kit.memory.bytesOf(games.child("a (2).txt")))
            assertArrayEquals(bytes(5), kit.memory.bytesOf(games.child("a.txt")))
            assertEquals(listOf(undo(games.child("a (2).txt"), source)), kit.undoSteps(id))
        }
}
