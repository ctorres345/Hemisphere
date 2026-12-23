package io.github.ctorres345.hemisphere.core.jobs.conflict

import io.github.ctorres345.hemisphere.core.fs.testing.FsCall
import io.github.ctorres345.hemisphere.core.jobs.InternalEntries
import io.github.ctorres345.hemisphere.core.jobs.JobCursor
import io.github.ctorres345.hemisphere.core.jobs.VOLUME_GONE
import io.github.ctorres345.hemisphere.core.jobs.answer
import io.github.ctorres345.hemisphere.core.jobs.awaitConflict
import io.github.ctorres345.hemisphere.core.jobs.awaitStatus
import io.github.ctorres345.hemisphere.core.jobs.db.toEntity
import io.github.ctorres345.hemisphere.core.jobs.move.MoveTestKit
import io.github.ctorres345.hemisphere.core.jobs.move.MoveTestKit.Companion.OLD
import io.github.ctorres345.hemisphere.core.jobs.move.MoveTestKit.Companion.bytes
import io.github.ctorres345.hemisphere.core.jobs.move.MoveTestKit.Companion.internal
import io.github.ctorres345.hemisphere.core.jobs.move.MoveTestKit.Companion.moveRequest
import io.github.ctorres345.hemisphere.core.jobs.move.MoveTestKit.Companion.sd
import io.github.ctorres345.hemisphere.core.jobs.onlyJob
import io.github.ctorres345.hemisphere.core.jobs.trash.TrashFolder
import io.github.ctorres345.hemisphere.core.jobs.waitFor
import io.github.ctorres345.hemisphere.core.model.ConflictChoice
import io.github.ctorres345.hemisphere.core.model.ConflictChoice.KeepBoth
import io.github.ctorres345.hemisphere.core.model.ConflictChoice.Replace
import io.github.ctorres345.hemisphere.core.model.ConflictChoice.Skip
import io.github.ctorres345.hemisphere.core.model.ConflictDetails
import io.github.ctorres345.hemisphere.core.model.ConflictSide
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.JobId
import io.github.ctorres345.hemisphere.core.model.JobStatus
import io.github.ctorres345.hemisphere.core.model.encode
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A conflict and its answer outlive a pause and the app's process (HEM-48). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ConflictRestartTest {
    private val kit = MoveTestKit()
    private val source = sd.child("a.txt")
    private val old = internal.child("a.txt")
    private val request = moveRequest(internal, source)

    @After
    fun tearDown() = kit.close()

    @Test
    fun `a waiting job comes back paused with its question, and Resume asks the same one`() =
        runBlocking<Unit> {
            seed()
            val id = kit.enqueue(request)
            val asked = kit.queue.awaitConflict(id)

            val restarted = restart()
            restarted.awaitStatus(id, JobStatus.Paused)
            // The name Keep both gives is worked out again when the job asks.
            assertEquals(asked.copy(details = asked.details.copy(keepBothName = null)), restarted.onlyJob().conflict)

            restarted.resume(id)
            assertEquals(asked.details, restarted.answer(id, Skip))
            restarted.awaitStatus(id, JobStatus.Done)
            assertArrayEquals(bytes(5, seed = 2), kit.memory.bytesOf(old))
        }

    @Test
    fun `a paused question asks the same again on Resume`() =
        runBlocking<Unit> {
            seed()
            val id = kit.enqueue(request)
            val asked = kit.queue.awaitConflict(id)
            kit.queue.pause(id)
            kit.awaitStatus(id, JobStatus.Paused)
            assertEquals(asked, kit.queue.onlyJob().conflict)

            kit.queue.resume(id)

            assertEquals(asked.details, kit.queue.answer(id, KeepBoth))
            assertEquals(JobStatus.Done, kit.awaitEnd(id))
            assertEquals(listOf("a (2).txt", "a.txt"), userNames())
        }

    @Test
    fun `apply to all outlives a restart`() =
        runBlocking<Unit> {
            seed()
            listOf("b.txt", "c.txt").forEach {
                kit.memory.putFile(sd.child(it), bytes(20))
                kit.memory.putFile(internal.child(it), bytes(5))
            }
            kit.memory.delete(internal.child("b.txt"))
            kit.memory.addFolder(internal.child("b.txt"))
            val id = kit.enqueue(moveRequest(internal, source, sd.child("b.txt"), sd.child("c.txt")))
            kit.queue.answer(id, Replace, applyToAll = true)
            kit.queue.awaitConflict(id)

            val restarted = restart()
            restarted.awaitStatus(id, JobStatus.Paused)
            restarted.resume(id)
            restarted.answer(id, Skip)

            restarted.awaitStatus(id, JobStatus.Done)
            assertArrayEquals(bytes(20), kit.memory.bytesOf(internal.child("c.txt")))
        }

    @Test
    fun `a run that died after the old file went to Trash finishes on Resume and records both steps`() =
        runBlocking<Unit> {
            val id = diedAfterTrashing()

            kit.queue.resume(id)

            assertEquals(JobStatus.Done, kit.awaitEnd(id))
            assertArrayEquals(bytes(20), kit.memory.bytesOf(old))
            assertNull(kit.entry(source))
            val records = kit.records(id)
            assertEquals(listOf("Replace", "UndoStep"), records.map { it.type })
            assertEquals(old.encode() to TRASH_ID, records[0].let { it.path to it.detail })
            assertArrayEquals(bytes(5, seed = 2), kit.memory.bytesOf(trashed))
            assertEquals(listOf("a.txt"), userNames())
        }

    @Test
    fun `a run that died after the old file went to Trash is reported when the job is cancelled`() =
        runBlocking<Unit> {
            val id = diedAfterTrashing()

            kit.queue.cancel(id)

            kit.jobs.waitFor { kit.records(id).size == 2 }
            val (removed, failed) = kit.records(id)
            assertEquals("Replace" to TRASH_ID, removed.type to removed.detail)
            assertEquals("Failure" to old.encode(), failed.type to failed.path)
            assertArrayEquals(bytes(20), kit.memory.bytesOf(source))
            assertArrayEquals(bytes(5, seed = 2), kit.memory.bytesOf(trashed))
            assertEquals(emptyList<String>(), userNames())
        }

    @Test
    fun `a run that died before the old file went to Trash still replaces it on Resume`() =
        runBlocking<Unit> {
            seed()
            kit.memory.putFile(writtenTemp, bytes(20), OLD)
            val id = diedInsideReplace()

            kit.queue.resume(id)

            assertEquals(JobStatus.Done, kit.awaitEnd(id))
            assertEquals(listOf("Replace", "UndoStep"), kit.records(id).map { it.type })
            assertArrayEquals(bytes(20), kit.memory.bytesOf(old))
        }

    @Test
    fun `a new file identical to the one it replaced is known as the job's own after a crash`() =
        runBlocking<Unit> {
            kit.memory.putFile(source, bytes(20), OLD)
            kit.memory.putFile(trashed, bytes(20), OLD)
            kit.memory.putFile(old, bytes(20), OLD)
            val id =
                diedInsideReplace(oldSize = 20) {
                    it.copy(replaced = true, renameDue = true)
                }

            kit.queue.resume(id)

            assertEquals(JobStatus.Done, kit.awaitEnd(id))
            assertNull(kit.entry(source))
            assertEquals(listOf("a.txt"), userNames())
            assertEquals(listOf("UndoStep"), kit.records(id).map { it.type })
        }

    @Test
    fun `a move that died after deleting its source finds its copy under the Keep both name`() =
        runBlocking<Unit> {
            kit.memory.addFolder(sd)
            kit.memory.putFile(internal.child("a (2).txt"), bytes(20), OLD)
            val id =
                kit.killed(
                    request,
                    JobCursor(
                        lastItem = "0/a.txt",
                        currentItem = "0/a.txt",
                        sourceSize = 20,
                        sourceModified = OLD.toEpochMilli(),
                        target = internal.child("a (2).txt"),
                    ),
                )

            kit.queue.resume(id)

            assertEquals(JobStatus.Done, kit.awaitEnd(id))
            assertEquals(listOf("a (2).txt"), userNames())
        }

    @Test
    fun `a card pulled as a resumed walk goes back into a folder pauses the job, and loses no file`() =
        runBlocking<Unit> {
            kit.memory.putFile(sd.child("Pack").child("b.txt"), bytes(20), OLD)
            kit.memory.addFolder(internal.child("Pack"))
            val id = kit.killed(moveRequest(internal, sd.child("Pack")), JobCursor(lastItem = "0/Pack"))
            kit.provider.beforeStat = { path ->
                if (path == internal || path == internal.child("Pack")) {
                    kit.memory.failNext(FsCall.Stat, FsError.NotFound)
                }
            }

            kit.queue.resume(id)

            kit.jobs.waitFor { kit.jobs.row(id).let { it.status == JobStatus.Paused.name && it.error == VOLUME_GONE } }
            kit.provider.beforeStat = {}
            kit.queue.resume(id)
            assertEquals(JobStatus.Done, kit.awaitEnd(id))
            assertEquals(emptyList<String>(), kit.records(id).map { it.type }.filter { it == "Failure" })
            assertArrayEquals(bytes(20), kit.memory.bytesOf(internal.child("Pack").child("b.txt")))
        }

    @Test
    fun `a merged folder that is missing on resume is recorded, not passed over`() =
        mergedFolderMissing(JobCursor(lastItem = "0/Pack/a.txt"))

    @Test
    fun `a merged folder that is missing before its first entry moved is recorded too`() =
        mergedFolderMissing(JobCursor(lastItem = "0/Pack"))

    private fun mergedFolderMissing(cursor: JobCursor) =
        runBlocking<Unit> {
            val pack = internal.child("x").child("Pack")
            kit.memory.putFile(pack.child("b.txt"), bytes(20), OLD)
            kit.memory.addFolder(internal.child("dst"))
            val id =
                kit.killed(moveRequest(internal.child("dst"), pack), cursor)

            kit.queue.resume(id)

            assertEquals(JobStatus.Done, kit.awaitEnd(id))
            assertEquals(listOf("Failure" to pack.encode()), kit.records(id).map { it.type to it.path })
            assertArrayEquals(bytes(20), kit.memory.bytesOf(pack.child("b.txt")))
        }

    private val writtenTemp = internal.child(".hemisphere-part-1-1")
    private val trashFolder = TrashFolder(kit.memory, internal)
    private val trashed = trashFolder.idFolder(TRASH_ID).child("a.txt")

    private fun seed() {
        kit.memory.putFile(source, bytes(20), OLD)
        kit.memory.putFile(old, bytes(5, seed = 2), OLD)
    }

    private suspend fun diedAfterTrashing(): JobId {
        kit.memory.putFile(source, bytes(20), OLD)
        kit.memory.putFile(trashed, bytes(5, seed = 2), OLD)
        kit.memory.addFolder(trashFolder.info)
        kit.memory.putFile(writtenTemp, bytes(20), OLD)
        return diedInsideReplace()
    }

    private suspend fun diedInsideReplace(
        oldSize: Long = 5,
        place: (JobCursor) -> JobCursor = { it },
    ): JobId {
        val id =
            kit.killed(
                request,
                place(
                    JobCursor(
                        bytesDone = 20,
                        tempCounter = 1,
                        tempPath = writtenTemp,
                        currentItem = "0/a.txt",
                        sourceSize = 20,
                        sourceModified = OLD.toEpochMilli(),
                        target = old,
                        replacing = TRASH_ID,
                    ),
                ),
            )
        val details =
            ConflictDetails(
                source,
                old,
                ConflictSide(Entry.Kind.File, 20, OLD),
                ConflictSide(Entry.Kind.File, oldSize, OLD),
                canReplace = true,
            )
        kit.jobs.database
            .conflicts()
            .insert(details.toEntity(id, Replace))
        return id
    }

    private fun restart() = kit.jobs.queue(runners = mapOf(request.kind to kit.runner))

    private suspend fun userNames() = kit.names(internal).filterNot { it == InternalEntries.TRASH_FOLDER }

    private companion object {
        const val TRASH_ID = "aaaaaaaaaaa1"
    }
}
