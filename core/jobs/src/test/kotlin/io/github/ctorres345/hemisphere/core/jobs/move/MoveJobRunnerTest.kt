package io.github.ctorres345.hemisphere.core.jobs.move

import io.github.ctorres345.hemisphere.core.fs.testing.FsCall
import io.github.ctorres345.hemisphere.core.jobs.JobCursor
import io.github.ctorres345.hemisphere.core.jobs.RecordType
import io.github.ctorres345.hemisphere.core.jobs.move.MoveTestKit.Companion.OLD
import io.github.ctorres345.hemisphere.core.jobs.move.MoveTestKit.Companion.TIMEOUT_MS
import io.github.ctorres345.hemisphere.core.jobs.move.MoveTestKit.Companion.bytes
import io.github.ctorres345.hemisphere.core.jobs.move.MoveTestKit.Companion.internal
import io.github.ctorres345.hemisphere.core.jobs.move.MoveTestKit.Companion.moveRequest
import io.github.ctorres345.hemisphere.core.jobs.move.MoveTestKit.Companion.sd
import io.github.ctorres345.hemisphere.core.jobs.move.MoveTestKit.Companion.undo
import io.github.ctorres345.hemisphere.core.jobs.onlyJob
import io.github.ctorres345.hemisphere.core.jobs.waitFor
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.JobStatus
import io.github.ctorres345.hemisphere.core.model.encode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A move inside one volume is one provider `move` per root, with no byte copied (HEM-46). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MoveJobRunnerTest {
    private val kit = MoveTestKit()
    private val roms = sd.child("ROMs")
    private val games = sd.child("Games")

    @After
    fun tearDown() = kit.close()

    @Test
    fun `a same-volume move uses one move call per root and copies no byte`() =
        runBlocking<Unit> {
            val data = bytes(37)
            kit.memory.putFile(roms.child("sub").child("a.bin"), data, OLD)
            kit.memory.putFile(sd.child("b.bin"), bytes(9))
            kit.memory.addFolder(games)

            val (id, status) = kit.moveAndWait(moveRequest(games, roms, sd.child("b.bin")))

            assertEquals(JobStatus.Done, status)
            assertEquals(2, kit.memory.callCount(FsCall.Move))
            assertEquals(0, kit.memory.callCount(FsCall.OpenRead))
            assertEquals(0, kit.memory.callCount(FsCall.OpenWrite))
            assertArrayEquals(data, kit.memory.bytesOf(games.child("ROMs").child("sub").child("a.bin")))
            assertNull(kit.entry(roms))
            assertNull(kit.entry(sd.child("b.bin")))
            assertEquals(
                listOf(undo(games.child("ROMs"), roms), undo(games.child("b.bin"), sd.child("b.bin"))),
                kit.undoSteps(id),
            )
        }

    @Test
    fun `without the move capability a same-volume move copies and deletes`() =
        runBlocking<Unit> {
            kit.memory.capabilities = kit.memory.capabilities.copy(move = false)
            val data = bytes(21)
            kit.memory.putFile(roms.child("a.bin"), data, OLD)
            kit.memory.addFolder(games)

            val (id, status) = kit.moveAndWait(moveRequest(games, roms))

            assertEquals(JobStatus.Done, status)
            assertEquals(0, kit.memory.callCount(FsCall.Move))
            assertArrayEquals(data, kit.memory.bytesOf(games.child("ROMs").child("a.bin")))
            assertNull(kit.entry(roms))
            assertEquals(listOf(undo(games.child("ROMs").child("a.bin"), roms.child("a.bin"))), kit.undoSteps(id))
            assertEquals(listOf(roms.encode() to games.child("ROMs").encode()), kit.removedFolders(id))
        }

    @Test
    fun `a copy-and-delete move inside one volume needs room for one file, not for all`() =
        runBlocking<Unit> {
            kit.memory.capabilities = kit.memory.capabilities.copy(move = false)
            listOf("a.bin", "b.bin", "c.bin").forEach { kit.memory.putFile(roms.child(it), bytes(200), OLD) }
            kit.memory.addFolder(games)
            kit.memory.setCapacity(sd.volume, 600 + 250)
            kit.provider.beforeFlush = {
                if (kit.queue
                        .onlyJob()
                        .progress.bytesTotal == null
                ) {
                    Thread.sleep(20)
                }
            }

            val (_, status) = kit.moveAndWait(moveRequest(games, roms))

            assertEquals(JobStatus.Done, status)
            assertEquals(listOf("a.bin", "b.bin", "c.bin"), kit.names(games.child("ROMs")))
            assertEquals(
                600L,
                kit.queue
                    .onlyJob()
                    .progress.bytesTotal,
            )
        }

    @Test
    fun `roots from another volume must fit even when one root frees its own space`() =
        runBlocking<Unit> {
            kit.memory.capabilities = kit.memory.capabilities.copy(move = false)
            val far = internal.child("far")
            kit.memory.putFile(roms.child("a.bin"), bytes(400), OLD)
            listOf("b.bin", "c.bin").forEach { kit.memory.putFile(far.child(it), bytes(400), OLD) }
            kit.memory.addFolder(games)
            kit.memory.setCapacity(sd.volume, 400 + 600)
            kit.provider.beforeFlush = {
                val counted =
                    kit.queue
                        .onlyJob()
                        .progress.bytesTotal != null
                if (!counted) Thread.sleep(20)
            }

            val id = kit.enqueue(moveRequest(games, roms, far))
            kit.awaitStatus(id, JobStatus.Paused)

            val state = kit.queue.onlyJob()
            assertEquals("NoSpace" to 1200L, state.error to state.progress.bytesTotal)
            assertEquals(listOf("b.bin", "c.bin"), kit.names(far))
            assertEquals(listOf("a.bin"), kit.names(roms))
        }

    @Test
    fun `a folder whose name another folder has merges into it with one move call per entry`() =
        runBlocking<Unit> {
            kit.memory.putFile(roms.child("a.bin"), bytes(5))
            kit.memory.putFile(sd.child("b.bin"), bytes(9))
            kit.memory.putFile(games.child("ROMs").child("old.bin"), bytes(3))

            val (id, status) = kit.moveAndWait(moveRequest(games, roms, sd.child("b.bin")))

            assertEquals(JobStatus.Done, status)
            assertEquals(listOf("a.bin", "old.bin"), kit.names(games.child("ROMs")))
            assertNull(kit.entry(roms))
            assertEquals(emptyList<Long>(), kit.provider.readOffsets)
            assertEquals(
                listOf(
                    undo(games.child("ROMs").child("a.bin"), roms.child("a.bin")),
                    undo(games.child("b.bin"), sd.child("b.bin")),
                ),
                kit.undoSteps(id),
            )
            assertEquals(listOf(roms.encode() to games.child("ROMs").encode()), kit.removedFolders(id))
        }

    @Test
    fun `a root moved by a run that died before saving it counts as moved`() =
        runBlocking<Unit> {
            kit.memory.putFile(games.child("ROMs").child("a.bin"), bytes(5))
            val id = kit.killed(moveRequest(games, roms), JobCursor(currentItem = "0/ROMs"))

            kit.queue.resume(id)

            assertEquals(JobStatus.Done, kit.awaitEnd(id))
            assertEquals(0, kit.memory.callCount(FsCall.OpenRead))
            assertEquals(listOf(undo(games.child("ROMs"), roms)), kit.undoSteps(id))
            assertEquals(listOf(RecordType.UndoStep.name), kit.records(id).map { it.type })
        }

    @Test
    fun `a missing root with no mark of an earlier run is a failure`() =
        runBlocking<Unit> {
            kit.memory.addFolder(games)

            val (id, status) = kit.moveAndWait(moveRequest(games, roms))

            assertEquals(JobStatus.Failed, status)
            assertEquals(listOf(RecordType.Failure.name), kit.records(id).map { it.type })
            assertEquals(FsError.NotFound.toString(), kit.records(id).single().detail)
        }

    @Test
    fun `a cancel during a whole-root move still records its Undo step`() =
        runBlocking<Unit> {
            kit.memory.putFile(roms.child("a.bin"), bytes(5))
            kit.memory.addFolder(games)
            val reached = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            kit.provider.beforeMove = {
                reached.complete(Unit)
                release.await()
            }
            val id = kit.enqueue(moveRequest(games, roms))
            withTimeout(TIMEOUT_MS) { reached.await() }

            kit.queue.cancel(id)
            release.complete(Unit)

            // The move runs to its end before the cancel lands; with nothing left, the job may end Done.
            assertTrue(kit.awaitEnd(id) in setOf(JobStatus.Cancelled, JobStatus.Done))
            assertNull(kit.entry(roms))
            assertEquals(listOf(undo(games.child("ROMs"), roms)), kit.undoSteps(id))
        }

    @Test
    fun `cancelling a run that died after an unrecorded whole-root move moves the root back`() =
        runBlocking<Unit> {
            kit.memory.putFile(games.child("ROMs").child("a.bin"), bytes(5))
            val id = kit.killed(moveRequest(games, roms), JobCursor(currentItem = "0/ROMs"))

            kit.queue.cancel(id)

            kit.jobs.waitFor { kit.entry(roms) != null }
            assertEquals(listOf("a.bin"), kit.names(roms))
            assertNull(kit.entry(games.child("ROMs")))
        }

    @Test
    fun `a root the provider moved and then answered with an error counts as moved`() =
        runBlocking<Unit> {
            kit.memory.putFile(roms.child("a.bin"), bytes(5))
            kit.memory.addFolder(games)
            kit.provider.errorAfterMove = FsError.Io("moved document is missing")

            val (id, status) = kit.moveAndWait(moveRequest(games, roms))

            assertEquals(JobStatus.Done, status)
            assertEquals(listOf(undo(games.child("ROMs"), roms)), kit.undoSteps(id))
            assertEquals(listOf(RecordType.UndoStep.name), kit.records(id).map { it.type })
        }
}
