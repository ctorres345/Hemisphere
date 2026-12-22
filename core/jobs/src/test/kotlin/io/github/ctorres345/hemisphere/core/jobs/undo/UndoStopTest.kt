package io.github.ctorres345.hemisphere.core.jobs.undo

import io.github.ctorres345.hemisphere.core.fs.testing.FsCall
import io.github.ctorres345.hemisphere.core.jobs.awaitStatus
import io.github.ctorres345.hemisphere.core.jobs.copy.ReadGate
import io.github.ctorres345.hemisphere.core.jobs.copy.WalkPosition
import io.github.ctorres345.hemisphere.core.jobs.db.toEntity
import io.github.ctorres345.hemisphere.core.jobs.id
import io.github.ctorres345.hemisphere.core.jobs.trash.TrashFolder
import io.github.ctorres345.hemisphere.core.jobs.undo.UndoTestKit.Companion.copy
import io.github.ctorres345.hemisphere.core.jobs.undo.UndoTestKit.Companion.move
import io.github.ctorres345.hemisphere.core.jobs.undo.UndoTestKit.Companion.newFolder
import io.github.ctorres345.hemisphere.core.jobs.undo.UndoTestKit.Companion.trash
import io.github.ctorres345.hemisphere.core.model.ConflictChoice
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.JobId
import io.github.ctorres345.hemisphere.core.model.JobStatus
import io.github.ctorres345.hemisphere.core.model.encode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Undo jobs that are paused, cancelled or killed on the way, and volumes that cannot do every step. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UndoStopTest {
    private val kit = UndoTestKit()
    private val games = kit.internal.child("Games")
    private val first = kit.sd.child("a.bin")
    private val second = kit.sd.child("b.bin")

    @After
    fun tearDown() = kit.close()

    private fun seed() {
        kit.file(first, "the first file, long")
        kit.file(second, "the second file, long")
        kit.memory.addFolder(games)
    }

    /** Undoes a move of both files to the other volume, up to the middle of the first copy back. */
    private suspend fun undoToMiddleOfCopy(): Pair<JobId, ReadGate> {
        val job = kit.run(move(games, first, second))
        val gate = ReadGate(after = 12)
        kit.provider.gate = gate
        val undo = checkNotNull(kit.queue.undo(job)).id()
        gate.reached.await()
        return undo to gate
    }

    @Test
    fun `an undo paused inside a file goes on after a restart`() =
        runBlocking<Unit> {
            seed()
            val before = kit.tree()
            val (undo, gate) = undoToMiddleOfCopy()
            kit.queue.pause(undo)
            gate.release()
            kit.queue.awaitStatus(undo, JobStatus.Paused)

            val restarted = kit.newQueue()
            restarted.resume(undo)

            assertEquals(JobStatus.Done, kit.awaitEnd(undo, on = restarted).status)
            assertEquals(before, kit.tree())
        }

    @Test
    fun `a file edited while its undo was paused stays, and its half copy is removed`() =
        runBlocking<Unit> {
            seed()
            val (undo, gate) = undoToMiddleOfCopy()
            kit.queue.pause(undo)
            gate.release()
            kit.queue.awaitStatus(undo, JobStatus.Paused)
            val moved = listOf(games.child("a.bin"), games.child("b.bin"))
            moved.forEach { kit.file(it, "edited", UndoTestKit.NOW) }

            kit.queue.resume(undo)

            assertEquals(JobStatus.Failed, kit.awaitEnd(undo).status)
            val expected = mapOf(games.toString() to null) + moved.associate { it.toString() to "edited" }
            assertEquals(expected, kit.tree())
        }

    @Test
    fun `a cancelled undo leaves each file whole and in one place`() =
        runBlocking<Unit> {
            seed()
            val files =
                kit
                    .tree()
                    .values
                    .filterNotNull()
                    .sorted()
            val (undo, gate) = undoToMiddleOfCopy()
            kit.queue.cancel(undo)
            gate.release()
            kit.awaitEnd(undo)
            assertEquals(null, kit.queue.undoable())

            assertEquals(
                files,
                kit
                    .tree()
                    .values
                    .filterNotNull()
                    .sorted(),
            )
        }

    @Test
    fun `an undo killed right after an entry came back from Trash does not take it for someone else's`() =
        runBlocking<Unit> {
            seed()
            val before = kit.tree()
            val job = kit.run(trash(first))
            val id =
                kit.jobs.database
                    .trash()
                    .onVolume(kit.sd.volume.value)
                    .single()
                    .trashName
            val held = TrashFolder(kit.memory, kit.sd).idFolder(id).child("a.bin")
            assertTrue(kit.memory.move(held, first) is FsResult.Ok)

            val undo = killedInFirstStep(job)
            val restarted = kit.newQueue()
            restarted.resume(undo)

            assertEquals(JobStatus.Done, kit.awaitEnd(undo, on = restarted).status)
            assertEquals(before, kit.tree())
            assertEquals(0, kit.trashed())
        }

    @Test
    fun `an undo killed after a copy back removed its source is done, also where times cannot be set`() =
        runBlocking<Unit> {
            seed()
            val before = kit.tree()
            val job = kit.run(move(games, first))
            kit.memory.delete(games.child("a.bin"))
            kit.file(first, "the first file, long", UndoTestKit.NOW)

            val undo = killedInFirstStep(job, temp = kit.sd.child(".hemisphere-part-2-1"))
            val restarted = kit.newQueue()
            restarted.resume(undo)

            assertEquals(JobStatus.Done, kit.awaitEnd(undo, on = restarted).status)
            assertEquals(before, kit.tree())
        }

    @Test
    fun `a job killed right before its end was saved can still be undone`() =
        runBlocking<Unit> {
            seed()
            val before = kit.tree()
            val job = kit.run(trash(first))
            kit.queue.undoable()
            kit.jobs.database
                .jobs()
                .setStatus(job.value, JobStatus.Running.name, null)

            val restarted = kit.newQueue()
            assertEquals(job, restarted.undoable()?.id)
            val undo = checkNotNull(restarted.undo(job)).id()

            assertEquals(JobStatus.Done, kit.awaitEnd(undo, on = restarted).status)
            assertEquals(before, kit.tree())
        }

    @Test
    fun `undo of a running delete also brings back the entry the cancel landed on`() =
        runBlocking<Unit> {
            seed()
            val before = kit.tree()
            val reached = CompletableDeferred<Unit>()
            kit.provider.afterMove = {
                reached.complete(Unit)
                awaitCancellation()
            }
            val job = kit.enqueue(trash(first, second))
            reached.await()

            assertEquals(JobStatus.Done, kit.undo(job).status)

            assertEquals(before, kit.tree())
            assertEquals(0, kit.trashed())
        }

    @Test
    fun `a copy edited after a kill between its Trash claim and its move is not taken away`() =
        runBlocking<Unit> {
            kit.file(first, "the new file")
            kit.file(games.child("a.bin"), "the old file")
            val job = kit.run(copy(games, first), ConflictChoice.Replace)
            kit.file(games.child("a.bin"), "edited", UndoTestKit.NOW)
            val edited = kit.tree()

            val undo = killedInFirstStep(job, claim = "claimed00001")
            val restarted = kit.newQueue()
            restarted.resume(undo)

            assertEquals(JobStatus.Failed, kit.awaitEnd(undo, on = restarted).status)
            assertEquals(edited, kit.tree())
        }

    @Test
    fun `old Trash items a waiting undo needs are not cleared`() =
        runBlocking<Unit> {
            seed()
            val before = kit.tree()
            val job = kit.run(trash(first))
            val undo = killedInFirstStep(job)

            assertTrue(kit.clearTrashAfterAMonth().isEmpty())

            val restarted = kit.newQueue()
            restarted.resume(undo)
            assertEquals(JobStatus.Done, kit.awaitEnd(undo, on = restarted).status)
            assertEquals(before, kit.tree())
        }

    @Test
    fun `an undo whose steps are gone fails instead of doing nothing`() =
        runBlocking<Unit> {
            seed()
            val undo = killedInFirstStep(kit.run(trash(first)))
            val row =
                kit.jobs.database
                    .undo()
                    .claimed()
                    .single()
            val restarted = kit.newQueue()
            restarted.undoable()
            kit.jobs.database
                .undo()
                .delete(row)

            restarted.resume(undo)

            assertEquals(JobStatus.Failed, kit.awaitEnd(undo, on = restarted).status)
        }

    @Test
    fun `the cleanup of a cancelled job never replaces the undo of a job that ended after it`() =
        runBlocking<Unit> {
            seed()
            val log = UndoLog(kit.jobs.database)
            val older = kit.run(trash(first))
            val mark = log.cancelling(older, trash(first))
            val newer = kit.run(trash(second))

            log.cleanedUp(older, trash(first), mark)

            assertEquals(newer, kit.queue.undoable()?.id)
        }

    @Test
    fun `a folder made just as its job is cancelled is removed by the undo`() =
        runBlocking<Unit> {
            kit.file(kit.sd.child("ROMs").child("a.bin"), "a file")
            kit.memory.addFolder(games)
            val before = kit.tree()
            for (request in listOf(newFolder(games.child("Saves")), move(games, kit.sd.child("ROMs")))) {
                val reached = CompletableDeferred<Unit>()
                val hold = CompletableDeferred<Unit>()
                kit.provider.afterCreateDirectory = {
                    reached.complete(Unit)
                    hold.await()
                }
                val job = kit.enqueue(request)
                reached.await()
                val undo = async { kit.undo(job) }
                delay(STOP_ASKED_MS)
                hold.complete(Unit)

                assertEquals(JobStatus.Done, undo.await().status)
                assertEquals(before, kit.tree())
            }
        }

    /** The reverse of [job] as a kill inside its first step leaves it. */
    private suspend fun killedInFirstStep(
        job: JobId,
        temp: FsPath? = null,
        claim: String? = null,
    ): JobId {
        assertEquals(job, kit.queue.undoable()?.id)
        val log = UndoLog(kit.jobs.database)
        val request = checkNotNull(log.reverseOf(job))
        log.claim(request)
        val row =
            request.toEntity().copy(
                status = JobStatus.Running.name,
                cursorLastItem = "0",
                tempPath = temp?.encode(),
                cursorRenameDue = temp != null,
                cursorReplacing = claim,
                cursorItem = WalkPosition(0, listOf("a.bin")).encode(),
            )
        return JobId(
            kit.jobs.database
                .jobs()
                .insert(row),
        )
    }

    @Test
    fun `a new folder goes to Trash where empty folders cannot be removed in one step`() =
        runBlocking<Unit> {
            seed()
            val before = kit.tree()
            val job = kit.run(newFolder(games.child("Saves")))
            kit.memory.failNext(FsCall.Delete, FsError.Unsupported)

            assertEquals(JobStatus.Done, kit.undo(job).status)

            assertEquals(before, kit.tree())
            assertEquals(1, kit.trashed())
        }

    @Test
    fun `a file whose source was kept has its copy sent to Trash`() =
        runBlocking<Unit> {
            seed()
            val before = kit.tree()
            kit.memory.failNext(FsCall.Delete, FsError.ReadOnly)
            val job = kit.run(move(games, first))
            assertEquals(before.size + 1, kit.tree().size)

            assertEquals(JobStatus.Done, kit.undo(job).status)

            assertEquals(before, kit.tree())
            assertEquals(1, kit.trashed())
        }

    @Test
    fun `a file that fails on the way is named as not undone, and the others come back`() =
        runBlocking<Unit> {
            seed()
            val job = kit.run(trash(first, second))
            kit.memory.failNext(FsCall.Move, FsError.ReadOnly)

            val undone = kit.undo(job)

            assertEquals(JobStatus.Failed, undone.status)
            assertEquals("Not everything could be undone. ReadOnly", undone.error)
            assertEquals("the first file, long", kit.tree()[first.toString()])
        }

    @Test
    fun `an undo of more files than it can claim one by one brings them all back`() =
        runBlocking<Unit> {
            val files = List(FILES) { kit.sd.child("f$it") }
            files.forEach { kit.file(it, it.name.orEmpty()) }
            val before = kit.tree()
            val job = kit.run(trash(*files.toTypedArray()))

            assertEquals(JobStatus.Done, kit.undo(job).status)

            assertEquals(before, kit.tree())
        }

    private companion object {
        /** Enough for the undo to ask for the cancel while the call is held. */
        const val STOP_ASKED_MS = 300L

        /** More than a page of steps, and more than the roots an undo claims one by one. */
        const val FILES = 1100
    }
}
