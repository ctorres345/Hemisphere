package io.github.ctorres345.hemisphere.core.jobs.extract

import io.github.ctorres345.hemisphere.core.archive.allArchives
import io.github.ctorres345.hemisphere.core.fs.RandomAccessOpener
import io.github.ctorres345.hemisphere.core.fs.WriteMode
import io.github.ctorres345.hemisphere.core.fs.testing.MemoryScratchSpace
import io.github.ctorres345.hemisphere.core.jobs.CardState
import io.github.ctorres345.hemisphere.core.jobs.InternalEntries
import io.github.ctorres345.hemisphere.core.jobs.JobCursor
import io.github.ctorres345.hemisphere.core.jobs.JobPausedException
import io.github.ctorres345.hemisphere.core.jobs.RoomJobQueue
import io.github.ctorres345.hemisphere.core.jobs.VolumeGuard
import io.github.ctorres345.hemisphere.core.jobs.answer
import io.github.ctorres345.hemisphere.core.jobs.awaitStatus
import io.github.ctorres345.hemisphere.core.jobs.copy.CopySizes
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyTestKit
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyTestKit.Companion.bytes
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyTestKit.Companion.root
import io.github.ctorres345.hemisphere.core.jobs.failure
import io.github.ctorres345.hemisphere.core.jobs.id
import io.github.ctorres345.hemisphere.core.jobs.needsCard
import io.github.ctorres345.hemisphere.core.jobs.onlyJob
import io.github.ctorres345.hemisphere.core.jobs.waitFor
import io.github.ctorres345.hemisphere.core.model.ConflictChoice
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.JobId
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobRequest
import io.github.ctorres345.hemisphere.core.model.JobState
import io.github.ctorres345.hemisphere.core.model.JobStatus
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.core.model.VolumeLimits
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.util.Base64
import java.util.zip.GZIPOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.random.Random

/** Extracting an archive into a folder beside it, on the walk of a copy (HEM-130). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ExtractJobRunnerTest {
    private val kit = CopyTestKit()
    private val archive = root.child("game.zip")
    private val folder = root.child("game")
    private val request = JobRequest(JobKind.Extract, listOf(archive), root, newName = "game")
    private var scratch = MemoryScratchSpace()
    private var sizes = CopySizes(CopyTestKit.CHUNK, CopyTestKit.CHECKPOINT)
    private val runner by lazy {
        ExtractJobRunner(
            kit.volumes,
            kit.jobs.oldFiles(kit.volumes),
            allArchives(scratch),
            RandomAccessOpener(scratch),
            Dispatchers.IO,
            sizes,
        )
    }
    private val queue: RoomJobQueue by lazy { newQueue() }

    private val card = Volume(root.volume, "SD card", Volume.Kind.SdCard, VolumeLimits.NONE)

    private fun newQueue() = kit.jobs.queue(mapOf(JobKind.Extract to runner), volumes = kit.volumes)

    @After
    fun tearDown() = kit.close()

    private fun putZip(vararg files: Pair<String, ByteArray>) {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            files.forEach { (path, bytes) ->
                zip.putNextEntry(ZipEntry(path).apply { time = TIME })
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        kit.memory.putFile(archive, out.toByteArray())
    }

    private suspend fun awaitEnd(id: JobId): JobState =
        withTimeout(CopyTestKit.TIMEOUT_MS) {
            queue.observe().first { list -> list.any { it.id == id && it.status.isFinished } }.first { it.id == id }
        }

    private suspend fun extract(answer: ConflictChoice? = null): JobState {
        val id = queue.enqueue(request).id()
        answer?.let { queue.answer(id, it, applyToAll = true) }
        return awaitEnd(id)
    }

    @Test
    fun `folders, bytes and times come out beside the archive`() =
        runBlocking<Unit> {
            putZip("a.bin" to bytes(37), "sub/deep/b.bin" to bytes(9), "empty/" to ByteArray(0), "zero" to ByteArray(0))

            val job = extract()

            assertEquals(JobStatus.Done, job.status)
            assertEquals(0, job.itemsFailed)
            assertArrayEquals(bytes(37), kit.memory.bytesOf(folder.child("a.bin")))
            assertArrayEquals(bytes(9), kit.memory.bytesOf(folder.child("sub").child("deep").child("b.bin")))
            assertEquals(TIME, kit.entry(folder.child("a.bin"))?.modified?.toEpochMilli())
            assertEquals(listOf("a.bin", "empty", "sub", "zero"), kit.names(folder))
            assertEquals(listOf("game", "game.zip"), kit.names(root))
        }

    @Test
    fun `an entry that leads out of the folder is never written and is reported`() =
        runBlocking<Unit> {
            putZip(
                "../evil" to bytes(5),
                "sub/../../evil" to bytes(5),
                ".Trash-Hemisphere/x" to bytes(5),
                "ok" to bytes(5),
            )

            val job = extract()

            assertEquals(JobStatus.Done, job.status)
            assertEquals(3, job.itemsFailed)
            assertEquals(FsError.Unsafe, job.failure)
            assertEquals(listOf("ok"), kit.names(folder))
            assertEquals(listOf("game", "game.zip"), kit.names(root))
        }

    @Test
    fun `an archive named like the app's own folder is not extracted into it`() =
        runBlocking<Unit> {
            putZip("info/x" to bytes(5))
            kit.memory.putFile(root.child(".Trash-hemisphere.zip"), checkNotNull(kit.memory.bytesOf(archive)))
            val trash = request.copy(roots = listOf(root.child(".Trash-hemisphere.zip")), newName = ".Trash-hemisphere")

            val job = awaitEnd(queue.enqueue(trash).id())

            assertEquals(JobStatus.Failed, job.status)
            assertNull(kit.entry(root.child(".Trash-hemisphere")))
        }

    @Test
    fun `an archive its storage cannot seek in is copied first and the copy is gone afterwards`() =
        runBlocking<Unit> {
            putZip("a" to bytes(5))
            kit.provider.randomAccessError = FsError.Unsupported

            val job = extract()

            assertEquals(JobStatus.Done to 0, job.status to job.itemsFailed)
            assertArrayEquals(bytes(5), kit.memory.bytesOf(folder.child("a")))
            assertFalse(scratch.files.single().isOpen)
        }

    @Test
    fun `a copy that does not fit says that internal storage is full and writes nothing`() =
        runBlocking<Unit> {
            scratch = MemoryScratchSpace(room = 10)
            putZip("a" to bytes(5))
            kit.provider.randomAccessError = FsError.Unsupported

            val job = extract()

            assertEquals(JobStatus.Failed, job.status)
            assertEquals(FsError.InternalStorageFull, job.failure)
            assertEquals(listOf("game.zip"), kit.names(root))
        }

    private val tar = root.child("game.tar.gz")

    /** A `tar.gz` with files in an order that is not that of their names. */
    private fun putTar(vararg files: Pair<String, ByteArray>) {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { packed ->
            files.forEach { (path, bytes) -> packed.writeTarFile(path, bytes) }
            packed.write(ByteArray(2 * TAR_BLOCK))
        }
        kit.memory.putFile(tar, out.toByteArray())
    }

    private fun OutputStream.writeTarFile(
        path: String,
        bytes: ByteArray,
    ) {
        val header = ByteArray(TAR_BLOCK)

        fun put(
            text: String,
            at: Int,
        ) = text.toByteArray().copyInto(header, at)
        put(path, 0)
        put("%011o".format(bytes.size), 124)
        put("%011o".format(TIME / 1000), 136)
        put("0", 156)
        put(" ".repeat(8), 148)
        put("%06o\u0000 ".format(header.sumOf { it.toInt() }), 148)
        write(header)
        write(bytes.copyOf((bytes.size + TAR_BLOCK - 1) / TAR_BLOCK * TAR_BLOCK))
    }

    @Test
    fun `a packed tar comes out whole and keeps only what comes too early`() =
        runBlocking<Unit> {
            putTar("c" to bytes(90, seed = 3), "a" to bytes(70, seed = 1), "b" to bytes(80, seed = 2))

            val job = awaitEnd(queue.enqueue(request.copy(roots = listOf(tar))).id())

            assertEquals(JobStatus.Done to 0, job.status to job.itemsFailed)
            assertArrayEquals(bytes(70, seed = 1), kit.memory.bytesOf(folder.child("a")))
            assertArrayEquals(bytes(80, seed = 2), kit.memory.bytesOf(folder.child("b")))
            assertArrayEquals(bytes(90, seed = 3), kit.memory.bytesOf(folder.child("c")))
            assertEquals(TIME, kit.entry(folder.child("c"))?.modified?.toEpochMilli())
            assertEquals(90, scratch.files.single().written)
            assertFalse(scratch.files.single().isOpen)
        }

    @Test
    fun `a packed tar paused in the middle of a file goes on there and keeps nothing it is done with`() =
        runBlocking<Unit> {
            putTar("a" to bytes(100), "b" to bytes(200, seed = 2), "c" to bytes(50, seed = 3))
            var flushes = 0
            kit.provider.beforeFlush = {
                // In "b": "a" has a dozen flushes.
                if (++flushes == 20) runBlocking { queue.pause(queue.onlyJob().id) }
            }
            val id = queue.enqueue(request.copy(roots = listOf(tar))).id()
            queue.awaitStatus(id, JobStatus.Paused)
            kit.provider.writeModes.clear()

            queue.resume(id)

            val job = awaitEnd(id)
            assertEquals(JobStatus.Done to 0, job.status to job.itemsFailed)
            assertEquals(WriteMode.Append, kit.provider.writeModes.first())
            assertArrayEquals(bytes(200, seed = 2), kit.memory.bytesOf(folder.child("b")))
            assertEquals(listOf("a", "b", "c"), kit.names(folder))
            assertEquals(0, scratch.files.size)
        }

    @Test
    fun `a cancel ends the unpacking that finds what a packed tar holds`() =
        runBlocking<Unit> {
            putTar("a" to Random(1).nextBytes(BIG))
            kit.provider.afterRandomAccess = { runBlocking { queue.cancel(queue.onlyJob().id) } }

            val id = queue.enqueue(request.copy(roots = listOf(tar))).id()

            queue.awaitStatus(id, JobStatus.Cancelled)
            kit.jobs.waitFor { kit.provider.openSources == 0 }
            assertNull(kit.entry(folder))
        }

    @Test
    fun `a card pulled while the archive opens pauses the job, which goes on once it is back`() =
        runBlocking<Unit> {
            putZip("a" to bytes(5))
            kit.volumes.mount(card, kit.provider)
            kit.provider.afterRandomAccess = { kit.provider.isPulled = true }
            assertGoesOnWhenBack(queue.enqueue(request).id(), "a")
        }

    @Test
    fun `a card pulled in the middle of a file pauses the job, which goes on once it is back`() =
        runBlocking<Unit> {
            sizes = CopySizes(chunk = 16 * 1024, checkpoint = 64 * 1024)
            putZip("big" to Random(1).nextBytes(BIG))
            kit.volumes.mount(card, kit.provider)
            kit.provider.beforeFlush = {
                kit.provider.beforeFlush = null
                kit.provider.isPulled = true
            }
            assertGoesOnWhenBack(queue.enqueue(request).id(), "big")
        }

    private suspend fun assertGoesOnWhenBack(
        id: JobId,
        vararg files: String,
    ) {
        queue.awaitStatus(id, JobStatus.Paused)
        assertTrue(queue.onlyJob().needsCard)
        kit.provider.isPulled = false

        queue.resume(id)

        val end = awaitEnd(id)
        assertEquals(JobStatus.Done to 0, end.status to end.itemsFailed)
        assertEquals(files.toList(), kit.names(folder))
    }

    /** The two parts of a rar with the empty files `a` and `b`. Only rar can make one. */
    private val rarSet =
        listOf(
            "UmFyIRoHAQBTKjRFAwEAAWsbR4EKAgIAAAAAAAEBYY+CPUIDBQAB",
            "UmFyIRoHAQDtVTTXBAEAAwHRSk4YCgICAAAAAAABAWIZsjo1AwUAAA==",
        ).map { Base64.getDecoder().decode(it) }

    private fun putRarSet(count: Int = rarSet.size): List<FsPath> =
        rarSet.take(count).mapIndexed { index, part ->
            root.child("game.part${index + 1}.rar").also { kit.memory.putFile(it, part) }
        }

    private fun requestFor(path: FsPath) = JobRequest(JobKind.Extract, listOf(path), root, newName = "game")

    @Test
    fun `a rar in parts comes out whole from any of them`() =
        runBlocking<Unit> {
            for (part in putRarSet()) {
                val job = awaitEnd(queue.enqueue(requestFor(part)).id())

                assertEquals(JobStatus.Done to 0, job.status to job.itemsFailed)
                assertEquals(listOf("a", "b"), kit.names(folder))
                assertEquals(0, kit.provider.openSources)
                kit.memory.delete(folder)
            }
        }

    @Test
    fun `whole rars that are called like parts are not taken for a set`() =
        runBlocking<Unit> {
            val whole =
                mapOf(
                    "one" to "UmFyIRoHAQDFGjMyAwEAAB0C0/gLAgAAAAAAAQNvbmUZsjo1AwUAAA==",
                    "two" to "UmFyIRoHAQDFGjMyAwEAAIoOdZMLAgAAAAAAAQN0d28Zsjo1AwUAAA==",
                )
            val paths =
                whole.values.mapIndexed { index, rar ->
                    root
                        .child(
                            "game.part${index + 1}.rar",
                        ).also { kit.memory.putFile(it, Base64.getDecoder().decode(rar)) }
                }
            for ((path, file) in paths.zip(whole.keys)) {
                assertEquals(JobStatus.Done, awaitEnd(queue.enqueue(requestFor(path)).id()).status)
                assertEquals(listOf(file), kit.names(folder))
                kit.memory.delete(folder)
            }

            kit.memory.putFile(paths.last(), checkNotNull(kit.memory.bytesOf(paths.last())).copyOf(20))
            assertEquals(FsError.Damaged, awaitEnd(queue.enqueue(requestFor(paths.last())).id()).failure)
            assertEquals(0, kit.provider.openSources)
        }

    @Test
    fun `a damaged file called like the next part of a whole set is not taken for that set`() =
        runBlocking<Unit> {
            val parts = putRarSet()
            val other = root.child("game.part${parts.size + 1}.rar")
            kit.memory.putFile(other, rarSet.first().copyOf(20))

            assertEquals(FsError.Damaged, awaitEnd(queue.enqueue(requestFor(other)).id()).failure)
            assertEquals(0, kit.provider.openSources)
            assertEquals(JobStatus.Done, awaitEnd(queue.enqueue(requestFor(parts.last())).id()).status)
        }

    @Test
    fun `a rar without its last part writes nothing`() =
        runBlocking<Unit> {
            val part = putRarSet(count = 1).single()

            assertEquals(FsError.Damaged, awaitEnd(queue.enqueue(requestFor(part)).id()).failure)
            assertEquals(listOf(part.name), kit.names(root))
        }

    @Test
    fun `parts that cannot all be opened are all closed`() =
        runBlocking<Unit> {
            val parts = putRarSet()
            kit.provider.randomAccessError = FsError.Unsupported
            scratch = MemoryScratchSpace(room = rarSet.first().size.toLong())

            val job = awaitEnd(queue.enqueue(requestFor(parts.first())).id())

            assertEquals(FsError.InternalStorageFull, job.failure)
            assertEquals("the first part, by itself and then in the set", 2, scratch.files.count { it.size() > 0 })
            assertTrue(scratch.files.none { it.isOpen })
        }

    @Test
    fun `what is no archive fails and writes nothing`() =
        runBlocking<Unit> {
            kit.memory.putFile(archive, bytes(500))

            val job = extract()

            assertEquals(JobStatus.Failed, job.status)
            assertEquals(FsError.Damaged, job.failure)
            assertEquals(listOf("game.zip"), kit.names(root))
        }

    @Test
    fun `a missing archive fails`() =
        runBlocking<Unit> {
            assertEquals(FsError.NotFound, extract().failure)
        }

    @Test
    fun `a file with changed bytes is not kept and the rest is`() =
        runBlocking<Unit> {
            putZip("a" to bytes(100), "b" to bytes(50))
            val zip = checkNotNull(kit.memory.bytesOf(archive))
            zip[60]++
            kit.memory.putFile(archive, zip)

            val job = extract()

            assertEquals(JobStatus.Done, job.status)
            assertEquals(FsError.Damaged, job.failure)
            assertEquals(1, job.itemsFailed)
            assertEquals(listOf("b"), kit.names(folder))
        }

    @Test
    fun `a taken name can be skipped`() =
        runBlocking<Unit> {
            putZip("a" to bytes(10), "b" to bytes(10))
            kit.memory.putFile(folder.child("a"), bytes(3))

            assertEquals(JobStatus.Done, extract(ConflictChoice.Skip).status)

            assertArrayEquals(bytes(3), kit.memory.bytesOf(folder.child("a")))
            assertEquals(listOf("a", "b"), kit.names(folder))
        }

    @Test
    fun `a taken name can be replaced`() =
        runBlocking<Unit> {
            putZip("a" to bytes(10), "b" to bytes(10))
            kit.memory.putFile(folder.child("a"), bytes(3))

            assertEquals(JobStatus.Done, extract(ConflictChoice.Replace).status)

            assertArrayEquals(bytes(10), kit.memory.bytesOf(folder.child("a")))
            assertEquals(listOf("a", "b"), kit.names(folder))
        }

    @Test
    fun `a name taken while its file was written asks, and the written file is kept`() =
        runBlocking<Unit> {
            for (answer in listOf(ConflictChoice.KeepBoth, ConflictChoice.Replace)) {
                putZip("a" to bytes(100))
                kit.memory.delete(folder.child("a"))
                kit.memory.delete(folder.child("a (2)"))
                kit.provider.beforeFlush = {
                    kit.provider.beforeFlush = null
                    kit.memory.putFile(folder.child("a"), bytes(3))
                }

                val end = extract(answer)

                assertEquals(JobStatus.Done to 0, end.status to end.itemsFailed)
                val kept = folder.child(if (answer == ConflictChoice.KeepBoth) "a (2)" else "a")
                assertArrayEquals(bytes(100), kit.memory.bytesOf(kept))
            }
        }

    @Test
    fun `an existing folder is merged into and a taken name asks`() =
        runBlocking<Unit> {
            putZip("a" to bytes(10), "b" to bytes(10))
            kit.memory.putFile(folder.child("a"), bytes(3))
            kit.memory.putFile(folder.child("mine"), bytes(3))

            assertEquals(JobStatus.Done, extract(ConflictChoice.KeepBoth).status)

            assertArrayEquals(bytes(3), kit.memory.bytesOf(folder.child("a")))
            assertArrayEquals(bytes(10), kit.memory.bytesOf(folder.child("a (2)")))
            assertEquals(listOf("a", "a (2)", "b", "mine"), kit.names(folder))
        }

    private suspend fun pausedInBig(): JobId {
        putZip("big" to bytes(200))
        kit.provider.beforeFlush = {
            kit.provider.beforeFlush = null
            runBlocking { queue.pause(queue.onlyJob().id) }
        }
        val id = queue.enqueue(request).id()
        queue.awaitStatus(id, JobStatus.Paused)
        assertTrue(kit.names(folder).any { it.startsWith(InternalEntries.COPY_TEMP_PREFIX) })
        kit.provider.writeModes.clear()
        return id
    }

    @Test
    fun `a paused job goes on in the middle of its file`() =
        runBlocking<Unit> {
            val paused = pausedInBig()

            queue.resume(paused)

            assertEquals(JobStatus.Done, awaitEnd(paused).status)
            assertEquals(listOf(WriteMode.Append), kit.provider.writeModes)
            assertArrayEquals(bytes(200), kit.memory.bytesOf(folder.child("big")))
            assertEquals(listOf("big"), kit.names(folder))
        }

    @Test
    fun `a job goes on in the middle of its file after the app was killed`() =
        runBlocking<Unit> {
            val paused = pausedInBig()
            // A kill saves nothing: the row is as the last checkpoint left it, and the temp file may be longer.
            kit.jobs.database.openHelper.writableDatabase
                .execSQL("UPDATE jobs SET status = 'Running', cursor_bytes = 1 WHERE id = ${paused.value}")

            val restarted = newQueue()
            restarted.awaitStatus(paused, JobStatus.Paused)
            restarted.resume(paused)

            restarted.awaitStatus(paused, JobStatus.Done)
            assertEquals(listOf(WriteMode.Append), kit.provider.writeModes)
            assertArrayEquals(bytes(200), kit.memory.bytesOf(folder.child("big")))
            assertEquals(listOf("big"), kit.names(folder))
        }

    @Test
    fun `an archive replaced while its job is paused never gives half of each`() =
        runBlocking<Unit> {
            val paused = pausedInBig()
            putZip("big" to bytes(200, seed = 2))

            queue.resume(paused)

            val end = awaitEnd(paused)
            assertEquals(JobStatus.Done to 0, end.status to end.itemsFailed)
            assertArrayEquals(bytes(200, seed = 2), kit.memory.bytesOf(folder.child("big")))
            assertEquals(listOf("big"), kit.names(folder))
        }

    @Test
    fun `a job whose archive is gone before it starts fails`() =
        runBlocking<Unit> {
            putZip("a" to bytes(4))
            kit.volumes.mount(card, kit.provider)
            kit.memory.delete(archive)

            VolumeGuard(kit.volumes).check(request, JobCursor(), CardState(stayed = false, proven = false))

            assertEquals(FsError.NotFound, extract().failure)
        }

    @Test
    fun `a cancelled job leaves no part of a file`() =
        runBlocking<Unit> {
            putZip("big" to bytes(200))
            kit.provider.beforeFlush = {
                kit.provider.beforeFlush = null
                runBlocking { queue.cancel(queue.onlyJob().id) }
            }
            val id = queue.enqueue(request).id()

            queue.awaitStatus(id, JobStatus.Cancelled)
            kit.jobs.waitFor { kit.names(folder).isEmpty() }
        }

    @Test
    fun `an archive too large for the card pauses before its file is written`() =
        runBlocking<Unit> {
            putZip("big" to bytes(200))
            val zip = checkNotNull(kit.memory.bytesOf(archive))
            kit.memory.setCapacity(root.volume, zip.size + 100L)

            val id = queue.enqueue(request).id()

            queue.awaitStatus(id, JobStatus.Paused)
            assertNull(kit.entry(folder.child("big")))
        }

    @Test
    fun `another card without the archive or the folder does not go on`() =
        runBlocking<Unit> {
            putZip("a" to bytes(4))
            kit.volumes.mount(card, kit.provider)
            val temp = folder.child(InternalEntries.COPY_TEMP_PREFIX + "1-1")
            val lost = JobCursor(currentItem = "0/game.zip/a", tempPath = temp, target = folder.child("a"))
            val unknown = CardState(stayed = false, proven = false)
            val guard = VolumeGuard(kit.volumes)

            suspend fun check(cursor: JobCursor) = guard.check(request, cursor, unknown)

            check(JobCursor())
            val asks = assertThrows(JobPausedException::class.java) { runBlocking { check(lost) } }
            assertTrue(asks.needsVolumeConfirmation)
            kit.memory.putFile(temp, bytes(1))
            check(lost)
            kit.memory.delete(archive)
            val gone = assertThrows(JobPausedException::class.java) { runBlocking { check(lost) } }
            assertFalse(gone.needsVolumeConfirmation)
        }

    private companion object {
        /** Even seconds: a zip keeps no finer time. */
        const val TIME = 1_600_000_000_000

        /** More than is read ahead at once. */
        const val BIG = 200_000

        const val TAR_BLOCK = 512
    }
}
