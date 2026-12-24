package io.github.ctorres345.hemisphere.core.jobs.move

import io.github.ctorres345.hemisphere.core.fs.testing.FsCall
import io.github.ctorres345.hemisphere.core.jobs.JobCursor
import io.github.ctorres345.hemisphere.core.jobs.RecordType
import io.github.ctorres345.hemisphere.core.jobs.answer
import io.github.ctorres345.hemisphere.core.jobs.awaitStatus
import io.github.ctorres345.hemisphere.core.jobs.copy.ReadGate
import io.github.ctorres345.hemisphere.core.jobs.failure
import io.github.ctorres345.hemisphere.core.jobs.move.MoveTestKit.Companion.OLD
import io.github.ctorres345.hemisphere.core.jobs.move.MoveTestKit.Companion.TIMEOUT_MS
import io.github.ctorres345.hemisphere.core.jobs.move.MoveTestKit.Companion.bytes
import io.github.ctorres345.hemisphere.core.jobs.move.MoveTestKit.Companion.internal
import io.github.ctorres345.hemisphere.core.jobs.move.MoveTestKit.Companion.moveRequest
import io.github.ctorres345.hemisphere.core.jobs.move.MoveTestKit.Companion.sd
import io.github.ctorres345.hemisphere.core.jobs.move.MoveTestKit.Companion.undo
import io.github.ctorres345.hemisphere.core.jobs.onlyJob
import io.github.ctorres345.hemisphere.core.jobs.waitFor
import io.github.ctorres345.hemisphere.core.model.ConflictChoice
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.JobId
import io.github.ctorres345.hemisphere.core.model.JobStatus
import io.github.ctorres345.hemisphere.core.model.encode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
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

/**
 * A move between internal storage and an SD card copies each file, then deletes its source only
 * once the copy is in place and checks out, so a stopped move leaves every file in exactly one
 * place (HEM-46).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MoveCrossVolumeTest {
    private val kit = MoveTestKit()
    private val roms = internal.child("ROMs")
    private val games = sd.child("Games")
    private val moved = games.child("ROMs")
    private val first = bytes(12)
    private val second = bytes(40, seed = 3)

    @After
    fun tearDown() = kit.close()

    @Test
    fun `a tree moves across volumes and leaves no source folder behind`() =
        runBlocking<Unit> {
            seedTwoFiles()
            kit.memory.addFolder(roms.child("void"))

            val (id, status) = kit.moveAndWait(moveRequest(games, roms))

            assertEquals(JobStatus.Done, status)
            assertEquals(0, kit.memory.callCount(FsCall.Move))
            assertArrayEquals(first, kit.memory.bytesOf(moved.child("a.bin")))
            assertArrayEquals(second, kit.memory.bytesOf(moved.child("sub").child("b.bin")))
            assertEquals(OLD, kit.entry(moved.child("a.bin"))?.modified)
            assertNull(kit.entry(roms))
            assertEquals(listOf("a.bin", "sub", "void"), kit.names(moved))
        }

    @Test
    fun `each moved entry has a record with its new and old path`() =
        runBlocking<Unit> {
            seedTwoFiles()

            val (id, _) = kit.moveAndWait(moveRequest(games, roms))

            assertEquals(
                listOf(
                    undo(moved.child("a.bin"), roms.child("a.bin")),
                    undo(moved.child("sub").child("b.bin"), roms.child("sub").child("b.bin")),
                ),
                kit.undoSteps(id),
            )
            assertEquals(
                listOf(
                    roms.child("sub").encode() to moved.child("sub").encode(),
                    roms.encode() to moved.encode(),
                ),
                kit.removedFolders(id),
            )
            val made = kit.records(id).filter { it.type == RecordType.FolderMade.name }
            assertEquals(
                listOf(
                    moved.encode() to roms.encode(),
                    moved.child("sub").encode() to roms.child("sub").encode(),
                ),
                made.map { it.path to it.detail },
            )
            assertEquals(6, kit.records(id).size)
        }

    @Test
    fun `a move stopped halfway leaves each file in exactly one place`() =
        runBlocking<Unit> {
            seedTwoFiles()
            val gate = ReadGate(after = 8)
            kit.provider.afterFirstRead = { kit.provider.gate = gate }
            val id = kit.enqueue(moveRequest(games, roms))
            withTimeout(TIMEOUT_MS) { gate.reached.await() }

            kit.queue.pause(id)
            gate.release()
            kit.awaitStatus(id, JobStatus.Paused)

            assertOnePlace(roms.child("a.bin"), moved.child("a.bin"), first)
            assertOnePlace(roms.child("sub").child("b.bin"), moved.child("sub").child("b.bin"), second)
            assertNull("the moved file's source is gone", kit.entry(roms.child("a.bin")))
            assertArrayEquals(second, kit.memory.bytesOf(roms.child("sub").child("b.bin")))

            kit.queue.resume(id)

            assertEquals(JobStatus.Done, kit.awaitEnd(id))
            assertNull(kit.entry(roms))
            assertArrayEquals(second, kit.memory.bytesOf(moved.child("sub").child("b.bin")))
            assertEquals(listOf("b.bin"), kit.names(moved.child("sub")))
        }

    @Test
    fun `a run killed after the copy landed but before the source was deleted deletes it on resume`() =
        runBlocking<Unit> {
            kit.memory.putFile(roms.child("a.bin"), first, OLD)
            kit.memory.putFile(moved.child("a.bin"), first, OLD)
            val id =
                kit.killed(
                    moveRequest(games, roms),
                    JobCursor(lastItem = "0/ROMs/a.bin", currentItem = "0/ROMs/a.bin"),
                )

            kit.queue.resume(id)

            assertEquals(JobStatus.Done, kit.awaitEnd(id))
            assertNull(kit.entry(roms))
            assertArrayEquals(first, kit.memory.bytesOf(moved.child("a.bin")))
            assertEquals(0, kit.memory.callCount(FsCall.OpenRead))
            // The file's Undo step was saved by the dead run, with the cursor: none is added twice.
            assertEquals(emptyList<Pair<String, String?>>(), kit.undoSteps(id))
            assertEquals(listOf(roms.encode() to moved.encode()), kit.removedFolders(id))
        }

    @Test
    fun `a run killed after the rename but before saving it moves the file once`() =
        runBlocking<Unit> {
            kit.memory.putFile(roms.child("a.bin"), first, OLD)
            kit.memory.putFile(moved.child("a.bin"), first, OLD)
            val temp = moved.child(".hemisphere-part-1-1")
            val id =
                kit.killed(
                    moveRequest(games, roms),
                    JobCursor(
                        lastItem = "0/ROMs",
                        // Saved right before the rename: the whole length, marked.
                        bytesDone = first.size.toLong(),
                        renameDue = true,
                        tempCounter = 1,
                        tempPath = temp,
                        currentItem = "0/ROMs/a.bin",
                        sourceSize = first.size.toLong(),
                        sourceModified = OLD.toEpochMilli(),
                    ),
                )

            kit.queue.resume(id)

            assertEquals(JobStatus.Done, kit.awaitEnd(id))
            assertNull(kit.entry(roms))
            assertEquals(listOf("a.bin"), kit.names(moved))
            assertEquals(listOf(undo(moved.child("a.bin"), roms.child("a.bin"))), kit.undoSteps(id))
        }

    @Test
    fun `a destination whose stat shows the wrong size keeps the source`() =
        runBlocking<Unit> {
            seedTwoFiles()
            kit.provider.growOnStat = moved.child("a.bin")

            val (id, status) = kit.moveAndWait(moveRequest(games, roms))

            assertEquals(JobStatus.Done, status)
            assertArrayEquals(first, kit.memory.bytesOf(roms.child("a.bin")))
            assertEquals(listOf("a.bin"), kit.names(roms))
            assertNull("the wrong-size copy is deleted", kit.entry(moved.child("a.bin")))
            val failure = kit.records(id).single { it.type == RecordType.Failure.name }
            assertEquals(roms.child("a.bin").encode(), failure.path)
            assertTrue(kit.undoSteps(id).none { it.second == roms.child("a.bin").encode() })
            assertTrue(kit.records(id).any { it.type == RecordType.SourceKept.name && it.path == roms.encode() })
        }

    @Test
    fun `a source folder that gains a file during the move is kept with that file`() =
        runBlocking<Unit> {
            seedTwoFiles()
            val late = roms.child("sub").child("late.txt")
            // After `sub` was listed: at the rename of its file, the second one.
            kit.provider.afterFirstRead = {
                kit.provider.afterFirstRead = {
                    kit.provider.beforeRename = { kit.memory.putFile(late, bytes(3)) }
                }
            }

            val (id, status) = kit.moveAndWait(moveRequest(games, roms))

            assertEquals(JobStatus.Done, status)
            assertEquals(listOf("sub"), kit.names(roms))
            assertEquals(listOf("late.txt"), kit.names(roms.child("sub")))
            assertNull(kit.entry(moved.child("sub").child("late.txt")))
            val kept = kit.records(id).filter { it.type == RecordType.SourceKept.name }.map { it.path }
            assertEquals(listOf(roms.child("sub").encode(), roms.encode()), kept)
            assertFalse("only folders stayed", kit.queue.onlyJob().hasFailures)
        }

    @Test
    fun `a source that cannot be deleted is recorded as copied and kept, and the copy stays`() =
        runBlocking<Unit> {
            kit.memory.putFile(roms.child("a.bin"), first, OLD)
            kit.memory.addFolder(games)
            kit.memory.failNext(FsCall.Delete, FsError.ReadOnly)

            val (id, status) = kit.moveAndWait(moveRequest(games, roms))

            assertEquals(JobStatus.Done, status)
            assertArrayEquals(first, kit.memory.bytesOf(roms.child("a.bin")))
            assertArrayEquals(first, kit.memory.bytesOf(moved.child("a.bin")))
            val types = kit.records(id).map { it.type }
            assertEquals(
                listOf(
                    RecordType.FolderMade.name,
                    RecordType.UndoStep.name,
                    RecordType.SourceKept.name,
                    RecordType.SourceKept.name,
                ),
                types,
            )
            assertEquals("Copied, source kept: ReadOnly", kit.records(id)[2].detail)
        }

    @Test
    fun `a move that could not delete an original counts it and says why, also after a restart`() =
        runBlocking<Unit> {
            kit.memory.putFile(roms.child("a.bin"), first, OLD)
            kit.memory.addFolder(games)
            kit.memory.failNext(FsCall.Delete, FsError.ReadOnly)

            val (id, _) = kit.moveAndWait(moveRequest(games, roms))

            val restarted = kit.jobs.queue()
            restarted.awaitStatus(id, JobStatus.Done)
            listOf(kit.queue.onlyJob(), restarted.onlyJob()).forEach {
                // The folder that stays is recorded too, but only the file is counted.
                assertEquals(0 to 1, it.itemsFailed to it.originalsKept)
                assertEquals(FsError.ReadOnly, it.failure)
            }
        }

    @Test
    fun `every file's place is saved before its rename, so a kill right after it is resumed`() =
        runBlocking<Unit> {
            kit.memory.putFile(roms.child("a.bin"), first, OLD)
            kit.memory.addFolder(games)
            var saved: Pair<String?, String?>? = null
            kit.provider.beforeRename = {
                val row = kit.jobs.row(JobId(1))
                saved = row.cursorItem to row.tempPath
            }

            val (id, status) = kit.moveAndWait(moveRequest(games, roms))

            assertEquals(JobStatus.Done, status)
            assertEquals(JobId(1), id)
            assertEquals("0/ROMs/a.bin", saved?.first)
            assertTrue("a temp path was saved", saved?.second != null)
        }

    @Test
    fun `a file of the same size already at the destination is never taken for the copy`() =
        runBlocking<Unit> {
            kit.memory.putFile(roms.child("a.bin"), first, OLD)
            val other = bytes(first.size, seed = 9)
            kit.memory.putFile(moved.child("a.bin"), other, OLD)

            val (id, status) = kit.moveAndWait(moveRequest(games, roms), ConflictChoice.Skip)

            assertEquals(JobStatus.Done, status)
            assertArrayEquals(first, kit.memory.bytesOf(roms.child("a.bin")))
            assertArrayEquals(other, kit.memory.bytesOf(moved.child("a.bin")))
            assertEquals(listOf("a.bin"), kit.names(moved))
            assertEquals(emptyList<Pair<String, String?>>(), kit.undoSteps(id))
        }

    @Test
    fun `a move where no copy checks out fails and keeps every source`() =
        runBlocking<Unit> {
            kit.memory.putFile(roms.child("a.bin"), first, OLD)
            kit.memory.addFolder(games)
            kit.provider.growOnStat = games.child("a.bin")

            val (_, status) = kit.moveAndWait(moveRequest(games, roms.child("a.bin")))

            assertEquals(JobStatus.Failed, status)
            assertArrayEquals(first, kit.memory.bytesOf(roms.child("a.bin")))
        }

    @Test
    fun `cancelling a run that died with its source due deletes the source`() =
        runBlocking<Unit> {
            kit.memory.putFile(roms.child("a.bin"), first, OLD)
            kit.memory.putFile(moved.child("a.bin"), first, OLD)
            val id =
                kit.killed(
                    moveRequest(games, roms),
                    JobCursor(lastItem = "0/ROMs/a.bin", currentItem = "0/ROMs/a.bin"),
                )

            kit.queue.cancel(id)

            kit.jobs.waitFor { kit.entry(roms.child("a.bin")) == null }
            assertOnePlace(roms.child("a.bin"), moved.child("a.bin"), first)
            assertArrayEquals(first, kit.memory.bytesOf(moved.child("a.bin")))
        }

    @Test
    fun `cancelling a run that died after a rename with no Undo step deletes the copy`() =
        runBlocking<Unit> {
            kit.memory.putFile(roms.child("a.bin"), first, OLD)
            // Another time: SAF cannot set it, and FAT rounds it.
            kit.memory.putFile(moved.child("a.bin"), first)
            val cursor =
                JobCursor(
                    lastItem = "0/ROMs",
                    currentItem = "0/ROMs/a.bin",
                    tempPath = moved.child(".hemisphere-part-x-1"),
                    bytesDone = first.size.toLong(),
                    renameDue = true,
                    sourceSize = first.size.toLong(),
                    sourceModified = OLD.toEpochMilli(),
                )
            val id = kit.killed(moveRequest(games, roms), cursor)

            kit.queue.cancel(id)

            kit.jobs.waitFor { kit.entry(moved.child("a.bin")) == null }
            assertOnePlace(roms.child("a.bin"), moved.child("a.bin"), first)
            assertArrayEquals(first, kit.memory.bytesOf(roms.child("a.bin")))
        }

    @Test
    fun `a resumed move never takes a same-size file already at the destination for its copy`() =
        runBlocking<Unit> {
            kit.memory.putFile(roms.child("a.bin"), first, OLD)
            val other = bytes(first.size, seed = 9)
            kit.memory.putFile(moved.child("a.bin"), other, OLD)
            val cursor =
                JobCursor(
                    lastItem = "0/ROMs",
                    currentItem = "0/ROMs/a.bin",
                    tempPath = moved.child(".hemisphere-part-x-1"),
                    // The whole length, saved by a flush and not right before a rename: no mark.
                    bytesDone = first.size.toLong(),
                    sourceSize = first.size.toLong(),
                    sourceModified = OLD.toEpochMilli(),
                )
            val id = kit.killed(moveRequest(games, roms), cursor)

            kit.queue.resume(id)
            kit.queue.answer(id, ConflictChoice.Skip)
            kit.awaitEnd(id)

            assertArrayEquals(first, kit.memory.bytesOf(roms.child("a.bin")))
            assertArrayEquals(other, kit.memory.bytesOf(moved.child("a.bin")))
            assertTrue(kit.undoSteps(id).none { it.second == roms.child("a.bin").encode() })
        }

    @Test
    fun `cancelling a run whose temp file went away never deletes a same-size file it did not make`() =
        runBlocking<Unit> {
            kit.memory.putFile(roms.child("a.bin"), first, OLD)
            val other = bytes(first.size, seed = 9)
            kit.memory.putFile(moved.child("a.bin"), other, OLD)
            val cursor =
                JobCursor(
                    lastItem = "0/ROMs",
                    currentItem = "0/ROMs/a.bin",
                    tempPath = moved.child(".hemisphere-part-x-1"),
                    bytesDone = first.size.toLong(),
                    sourceSize = first.size.toLong(),
                    sourceModified = OLD.toEpochMilli(),
                )
            // The cleanup a cancel runs, called directly so the checks below come after it.
            val records = kit.runner.cancelled(moveRequest(games, roms), cursor)

            assertEquals(emptyList<RecordType>(), records.map { it.type })

            assertArrayEquals(first, kit.memory.bytesOf(roms.child("a.bin")))
            assertArrayEquals(other, kit.memory.bytesOf(moved.child("a.bin")))
        }

    @Test
    fun `a source rewritten at the same size after its copy landed is kept on resume`() =
        runBlocking<Unit> {
            seedRewrittenSource()
            val id = kit.killed(moveRequest(games, roms), sourceDue)

            kit.queue.resume(id)
            kit.awaitEnd(id)

            assertArrayEquals(rewritten, kit.memory.bytesOf(roms.child("a.bin")))
            assertArrayEquals(first, kit.memory.bytesOf(moved.child("a.bin")))
            assertTrue(kit.records(id).any { it.type == RecordType.SourceKept.name })
        }

    @Test
    fun `a source rewritten at the same size after its copy landed is kept on cancel`() =
        runBlocking<Unit> {
            seedRewrittenSource()
            // The cleanup a cancel runs, called directly so the checks below come after it.
            val records = kit.runner.cancelled(moveRequest(games, roms), sourceDue)

            assertEquals(listOf(RecordType.SourceKept), records.map { it.type })

            assertArrayEquals(rewritten, kit.memory.bytesOf(roms.child("a.bin")))
            assertArrayEquals(first, kit.memory.bytesOf(moved.child("a.bin")))
        }

    @Test
    fun `a source delete that answers not found while the file is still there records it as kept`() =
        runBlocking<Unit> {
            kit.memory.putFile(roms.child("a.bin"), first, OLD)
            kit.memory.addFolder(games)
            kit.memory.failNext(FsCall.Delete, FsError.NotFound)

            val (id, _) = kit.moveAndWait(moveRequest(games, roms))

            assertArrayEquals(first, kit.memory.bytesOf(roms.child("a.bin")))
            assertTrue(
                kit.records(id).any {
                    it.type == RecordType.SourceKept.name && it.path == roms.child("a.bin").encode()
                },
            )
        }

    @Test
    fun `cancelling a run with its source due while the card is out saves the source as kept`() =
        runBlocking<Unit> {
            kit.memory.putFile(roms.child("a.bin"), first, OLD)
            kit.memory.putFile(moved.child("a.bin"), first, OLD)
            val id = kit.killed(moveRequest(games, roms), sourceDue)
            kit.volumes.unmount(sd.volume)

            kit.queue.cancel(id)

            kit.jobs.waitFor { kit.records(id).isNotEmpty() }
            val record = kit.records(id).single()
            assertEquals(RecordType.SourceKept.name, record.type)
            assertEquals(roms.child("a.bin").encode(), record.path)
        }

    private val rewritten = bytes(first.size, seed = 5)

    /** The mark a run saves with a file's Undo step, with its source as it was then. */
    private val sourceDue =
        JobCursor(
            lastItem = "0/ROMs/a.bin",
            currentItem = "0/ROMs/a.bin",
            sourceSize = first.size.toLong(),
            sourceModified = OLD.toEpochMilli(),
        )

    private fun seedRewrittenSource() {
        kit.memory.putFile(roms.child("a.bin"), rewritten)
        kit.memory.putFile(moved.child("a.bin"), first, OLD)
    }

    private fun seedTwoFiles() {
        kit.memory.putFile(roms.child("a.bin"), first, OLD)
        kit.memory.putFile(roms.child("sub").child("b.bin"), second, OLD)
        kit.memory.addFolder(games)
    }

    @Test
    fun `a cancel after a file landed still deletes its source`() =
        runBlocking<Unit> {
            seedTwoFiles()
            val landed = moved.child("a.bin")
            val reached = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            kit.provider.beforeRename = {
                kit.provider.beforeStat = { path ->
                    if (path == landed && reached.complete(Unit)) release.await()
                }
            }
            val id = kit.enqueue(moveRequest(games, roms))
            withTimeout(TIMEOUT_MS) { reached.await() }

            kit.queue.cancel(id)
            release.complete(Unit)

            assertEquals(JobStatus.Cancelled, kit.awaitEnd(id))
            assertOnePlace(roms.child("a.bin"), landed, first)
            assertArrayEquals(first, kit.memory.bytesOf(landed))
            assertEquals(listOf(undo(landed, roms.child("a.bin"))), kit.undoSteps(id))
            assertArrayEquals(second, kit.memory.bytesOf(roms.child("sub").child("b.bin")))
        }

    /** The file is complete in exactly one of [source] and [copy]; a temp file is not a copy. */
    private suspend fun assertOnePlace(
        source: FsPath,
        copy: FsPath,
        data: ByteArray,
    ) {
        val complete = listOf(source, copy).count { kit.memory.bytesOf(it)?.contentEquals(data) == true }
        assertEquals("$source in exactly one place", 1, complete)
    }
}
