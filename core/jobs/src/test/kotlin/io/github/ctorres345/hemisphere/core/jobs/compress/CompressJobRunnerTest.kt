package io.github.ctorres345.hemisphere.core.jobs.compress

import io.github.ctorres345.hemisphere.core.fs.testing.FsCall
import io.github.ctorres345.hemisphere.core.jobs.InternalEntries
import io.github.ctorres345.hemisphere.core.jobs.RoomJobQueue
import io.github.ctorres345.hemisphere.core.jobs.answer
import io.github.ctorres345.hemisphere.core.jobs.awaitStatus
import io.github.ctorres345.hemisphere.core.jobs.copy.CopySizes
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyTestKit
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyTestKit.Companion.OLD
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyTestKit.Companion.bytes
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyTestKit.Companion.root
import io.github.ctorres345.hemisphere.core.jobs.copy.ReadGate
import io.github.ctorres345.hemisphere.core.jobs.failure
import io.github.ctorres345.hemisphere.core.jobs.id
import io.github.ctorres345.hemisphere.core.jobs.needsSpace
import io.github.ctorres345.hemisphere.core.jobs.waitFor
import io.github.ctorres345.hemisphere.core.model.ConflictChoice
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.JobId
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobProgress
import io.github.ctorres345.hemisphere.core.model.JobRequest
import io.github.ctorres345.hemisphere.core.model.JobState
import io.github.ctorres345.hemisphere.core.model.JobStatus
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.model.VolumeLimits
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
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
import java.io.ByteArrayInputStream
import java.time.Instant
import java.util.zip.ZipInputStream
import kotlin.random.Random

/** Packing files into a zip beside them, on the walk of a copy (HEM-136). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CompressJobRunnerTest {
    private var kit = CopyTestKit()
    private val games = root.child("Games")
    private val saves = games.child("Saves")
    private val zip = games.child("Saves.zip")
    private val request = JobRequest(JobKind.Compress, listOf(saves), games, newName = "Saves.zip")
    private val queue: RoomJobQueue by lazy { newQueue() }

    private fun newQueue(): RoomJobQueue {
        val sizes = CopySizes(chunk = 4096, checkpoint = 64 * 1024)
        val runner = CompressJobRunner(kit.volumes, kit.jobs.oldFiles(kit.volumes), Dispatchers.IO, sizes)
        return kit.jobs.queue(mapOf(JobKind.Compress to runner), volumes = kit.volumes)
    }

    @After
    fun tearDown() = kit.close()

    private fun put(
        path: FsPath,
        size: Int = 20,
    ) = kit.memory.putFile(path, bytes(size), OLD)

    private suspend fun awaitEnd(id: JobId): JobState =
        withTimeout(CopyTestKit.TIMEOUT_MS) {
            queue.observe().first { list -> list.any { it.id == id && it.status.isFinished } }.first { it.id == id }
        }

    private suspend fun compress(
        request: JobRequest = this.request,
        answer: ConflictChoice? = null,
    ): JobState {
        val id = queue.enqueue(request).id()
        answer?.let { queue.answer(id, it) }
        return awaitEnd(id)
    }

    private fun read(path: FsPath = zip): Map<String, ByteArray> =
        ZipInputStream(ByteArrayInputStream(kit.memory.bytesOf(path))).use { input ->
            generateSequence { input.nextEntry }.associate { it.name to input.readBytes() }
        }

    @Test
    fun `folders, empty ones too, and files go into one zip`() =
        runBlocking<Unit> {
            put(saves.child("b.sav"), size = 37)
            put(saves.child("a").child("deep.sav"), size = 0)
            kit.memory.addFolder(saves.child("empty"))
            put(games.child("notes.txt"), size = 9)

            val job = compress(request.copy(roots = listOf(saves, games.child("notes.txt"))))

            assertEquals(JobStatus.Done, job.status)
            assertEquals(JobProgress(6, 6, 46, 46), job.progress)
            val packed = read()
            assertEquals(
                listOf("Saves/", "Saves/a/", "Saves/a/deep.sav", "Saves/b.sav", "Saves/empty/", "notes.txt"),
                packed.keys.toList(),
            )
            assertArrayEquals(bytes(37), packed["Saves/b.sav"])
            assertEquals(listOf("Saves", "Saves.zip", "notes.txt"), kit.names(games))
        }

    @Test
    fun `files and folders keep their dates`() =
        runBlocking<Unit> {
            put(saves.child("a.sav"))
            kit.memory.setTimes(saves, FOLDER_TIME)

            compress()

            val times =
                ZipInputStream(ByteArrayInputStream(kit.memory.bytesOf(zip))).use { input ->
                    generateSequence { input.nextEntry }.associate { it.name to it.lastModifiedTime.toInstant() }
                }
            assertEquals(mapOf("Saves/" to FOLDER_TIME, "Saves/a.sav" to OLD), times)
        }

    @Test
    fun `the app's own files and the zip itself stay out`() =
        runBlocking<Unit> {
            put(saves.child("a.sav"))
            put(saves.child(InternalEntries.TRASH_FOLDER).child("old"))
            put(saves.child("${InternalEntries.COPY_TEMP_PREFIX}7-1"))

            val job = compress(request.copy(destination = saves, newName = "all.zip"))

            assertEquals(JobStatus.Done, job.status)
            assertEquals(setOf("Saves/", "Saves/a.sav"), read(saves.child("all.zip")).keys)
        }

    @Test
    fun `an old zip that is replaced stays out, one that is kept goes in`() =
        runBlocking<Unit> {
            put(saves.child("a.sav"))
            put(saves.child("all.zip"))
            val inside = request.copy(destination = saves, newName = "all.zip")

            compress(inside, ConflictChoice.KeepBoth)
            assertEquals(setOf("Saves/", "Saves/a.sav", "Saves/all.zip"), read(saves.child("all (2).zip")).keys)

            val job = compress(inside, ConflictChoice.Replace)
            assertEquals(JobProgress(3, 3, job.progress.bytesDone, job.progress.bytesDone), job.progress)
            assertEquals(setOf("Saves/", "Saves/a.sav", "Saves/all (2).zip"), read(saves.child("all.zip")).keys)
        }

    @Test
    fun `files of one name from two folders both go in`() =
        runBlocking<Unit> {
            put(saves.child("a").child("GAME.sav"), size = 5)
            put(saves.child("b").child("game.sav"), size = 6)

            compress(request.copy(roots = listOf("a/GAME.sav", "b/game.sav").map { it.inside(saves) }))

            assertEquals(mapOf("GAME.sav" to 5, "game (2).sav" to 6), read().mapValues { it.value.size })
        }

    @Test
    fun `a file that cannot be read fails the job, is named, and leaves no zip`() =
        runBlocking<Unit> {
            put(saves.child("a.sav"))
            put(saves.child("b.sav"))
            kit.provider.onOpenRead = { FsError.AccessDenied.takeIf { _ -> it == saves.child("b.sav") } }

            val job = compress()

            assertEquals(JobStatus.Failed, job.status)
            assertEquals(FsError.AccessDenied, job.failure)
            assertEquals(saves.child("b.sav"), job.currentItem)
            assertEquals(listOf("Saves"), kit.names(games))
        }

    @Test
    fun `a folder that cannot be listed is named too`() =
        runBlocking<Unit> {
            put(saves.child("locked").child("b.sav"))
            kit.provider.listError = saves.child("locked") to FsError.AccessDenied

            val job = compress()

            assertEquals(JobStatus.Failed, job.status)
            assertEquals(saves.child("locked"), job.currentItem)
            assertEquals(listOf("Saves"), kit.names(games))
        }

    @Test
    fun `a cancel leaves nothing`() =
        runBlocking<Unit> {
            kit.memory.putFile(saves.child("a.sav"), Random(1).nextBytes(400_000))
            val gate = ReadGate(after = 200_000)
            kit.provider.gate = gate

            val id = queue.enqueue(request).id()
            withTimeout(CopyTestKit.TIMEOUT_MS) { gate.reached.await() }
            queue.cancel(id)
            gate.release()

            assertEquals(JobStatus.Cancelled, awaitEnd(id).status)
            kit.jobs.waitFor { kit.names(games) == listOf("Saves") }
        }

    @Test
    fun `after a pause the zip is made again, whole`() =
        runBlocking<Unit> {
            val noise = Random(1).nextBytes(400_000)
            kit.memory.putFile(saves.child("a.sav"), noise)
            val gate = ReadGate(after = 200_000)
            kit.provider.gate = gate

            val id = queue.enqueue(request).id()
            withTimeout(CopyTestKit.TIMEOUT_MS) { gate.reached.await() }
            queue.pause(id)
            gate.release()
            queue.awaitStatus(id, JobStatus.Paused)
            queue.resume(id)

            assertEquals(JobProgress(2, 2, 400_000, 400_000), awaitEnd(id).progress)
            assertArrayEquals(noise, read()["Saves/a.sav"])
            assertEquals(listOf("Saves", "Saves.zip"), kit.names(games))
        }

    @Test
    fun `a file that grows while it is packed starts the zip over`() =
        runBlocking<Unit> {
            put(saves.child("a.sav"), size = 20)
            kit.provider.onOpenRead = {
                kit.provider.onOpenRead = null
                put(saves.child("a.sav"), size = 30)
                null
            }

            assertEquals(JobStatus.Done, compress().status)
            assertArrayEquals(bytes(30), read()["Saves/a.sav"])
        }

    @Test
    fun `a save rewritten in its old size while it is packed starts the zip over`() =
        runBlocking<Unit> {
            val rewritten = bytes(20, seed = 9)
            put(saves.child("a.sav"), size = 20)
            kit.provider.afterFirstRead = { kit.memory.putFile(saves.child("a.sav"), rewritten, CopyTestKit.NOW) }

            assertEquals(JobStatus.Done, compress().status)
            assertArrayEquals(rewritten, read()["Saves/a.sav"])
        }

    @Test
    fun `a file that grew after its folder was listed is packed as it is now`() =
        runBlocking<Unit> {
            put(saves.child("a.sav"))
            put(saves.child("b.sav"), size = 20)
            var opened = 0
            kit.provider.onOpenRead = {
                if (opened++ == 0) put(saves.child("b.sav"), size = 30)
                null
            }

            assertEquals(JobStatus.Done, compress().status)
            assertArrayEquals(bytes(30), read()["Saves/b.sav"])
            assertEquals("each file is opened once", 2, opened)
        }

    @Test
    fun `a pulled card of a later file pauses the job, and the zip is made once it is back`() =
        runBlocking<Unit> {
            val card = Volume(VolumeId("card"), "Card", Volume.Kind.SdCard)
            val onCard = FsPath.root(card.id).child("c.sav")
            kit.volumes.mount(card, kit.provider)
            put(saves.child("a.sav"))
            put(onCard)
            kit.provider.onOpenRead = { path ->
                if (path == onCard) kit.volumes.unmount(card.id)
                FsError.VolumeUnavailable.takeIf { path == onCard }
            }

            val id = queue.enqueue(request.copy(roots = listOf(saves, onCard))).id()
            queue.awaitStatus(id, JobStatus.Paused)
            assertEquals(listOf("Saves"), kit.names(games))
            kit.provider.onOpenRead = null
            kit.volumes.mount(card, kit.provider)
            queue.resume(id)

            assertEquals(JobStatus.Done, awaitEnd(id).status)
            assertEquals(setOf("Saves/", "Saves/a.sav", "c.sav"), read().keys)
        }

    @Test
    fun `a full storage pauses the job and keeps no part of the zip`() =
        runBlocking<Unit> {
            kit.memory.putFile(saves.child("a.sav"), Random(1).nextBytes(400_000))
            kit.memory.setCapacity(root.volume, 500_000)

            val id = queue.enqueue(request).id()
            queue.awaitStatus(id, JobStatus.Paused)

            assertTrue(
                queue
                    .observe()
                    .value
                    .single()
                    .needsSpace,
            )
            assertEquals(listOf("Saves"), kit.names(games))
        }

    @Test
    fun `a zip too large for its card fails and no file is blamed`() =
        runBlocking<Unit> {
            kit.close()
            kit = CopyTestKit(VolumeLimits(maxFileSize = 1000))
            kit.memory.putFile(saves.child("a.sav"), Random(1).nextBytes(100_000))

            val job = compress()

            assertEquals(FsError.FileTooLarge, job.failure)
            assertNull(job.currentItem)
            assertEquals(listOf("Saves"), kit.names(games))
        }

    @Test
    fun `a name of the app's own is refused`() =
        runBlocking<Unit> {
            put(saves.child("a.sav"))

            assertEquals(JobStatus.Failed, compress(request.copy(newName = InternalEntries.TRASH_FOLDER)).status)
            assertEquals(0, kit.memory.callCount(FsCall.OpenWrite))
        }

    private fun String.inside(folder: FsPath): FsPath = split('/').fold(folder) { path, name -> path.child(name) }

    private companion object {
        val FOLDER_TIME: Instant = Instant.parse("2019-05-06T07:08:10Z")
    }
}
