package io.github.ctorres345.hemisphere.core.jobs

import io.github.ctorres345.hemisphere.core.fs.VolumeRepository
import io.github.ctorres345.hemisphere.core.fs.testing.FakeVolumeRepository
import io.github.ctorres345.hemisphere.core.fs.testing.FsCall
import io.github.ctorres345.hemisphere.core.fs.testing.InMemoryProvider
import io.github.ctorres345.hemisphere.core.fs.testing.StreamFault
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyJobRunner
import io.github.ctorres345.hemisphere.core.jobs.copy.ReadGate
import io.github.ctorres345.hemisphere.core.jobs.copy.TestProvider
import io.github.ctorres345.hemisphere.core.jobs.move.MoveJobRunner
import io.github.ctorres345.hemisphere.core.jobs.trash.PermanentDeleteJobRunner
import io.github.ctorres345.hemisphere.core.jobs.trash.TrashJobRunner
import io.github.ctorres345.hemisphere.core.jobs.trash.TrashSupport
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.JobId
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobRequest
import io.github.ctorres345.hemisphere.core.model.JobStatus
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.core.model.VolumeId
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

/** A pulled card pauses the jobs that touch it, and they go on only on the same card (HEM-50). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class VolumeRemovedTest {
    private val memory = InMemoryProvider(clock = { OLD })
    private val provider = TestProvider(memory)
    private val volumes = FakeVolumeRepository(provider, internal).also { it.mount(card, provider) }
    private val kit = JobsTestKit()
    private val runners =
        mapOf(
            JobKind.Copy to
                CopyJobRunner(volumes, kit.oldFiles(volumes), archiveOpener(), Dispatchers.IO, CHUNK, CHECKPOINT),
            JobKind.Move to MoveJobRunner(volumes, kit.oldFiles(volumes), Dispatchers.IO, CHUNK, CHECKPOINT),
            JobKind.Delete to PermanentDeleteJobRunner(volumes, kit.locks),
            JobKind.Trash to TrashJobRunner(volumes, kit.locks, TrashSupport(volumes), kit.database),
        )
    private val queue by lazy { kit.queue(runners, volumes) }
    private val data = ByteArray(40) { it.toByte() }

    @After
    fun tearDown() = kit.close()

    @Test
    fun `unmounting pauses the running, queued and paused jobs of the volume and no others`() =
        runBlocking<Unit> {
            val gated = kit.queue(volumes = volumes)
            val running = gated.enqueue(copy(internal.child("a"), to = sd.child("x"))).id()
            val queued = gated.enqueue(copy(internal.child("b"), to = sd.child("y"))).id()
            val other = gated.enqueue(copy(internal.child("c"), to = internal.child("z"))).id()
            val paused = gated.enqueue(delete(sd.child("d"))).id()
            gated.pause(paused)
            gated.awaitStatus(running, JobStatus.Running)
            gated.awaitStatus(other, JobStatus.Running)
            gated.awaitStatus(paused, JobStatus.Paused)

            volumes.unmount(sd.volume)

            listOf(running, queued, paused).forEach { id ->
                kit.waitFor { gated.state(id).let { it.status == JobStatus.Paused && it.error == VOLUME_GONE } }
                assertEquals(VOLUME_GONE, kit.row(id).error)
            }
            assertEquals(JobStatus.Running, gated.statusOf(other))
        }

    @Test
    fun `losing access to internal storage pauses its jobs, though it stays listed`() =
        runBlocking<Unit> {
            val gated = kit.queue(volumes = volumes)
            val own = gated.enqueue(copy(internal.child("a"), to = internal.child("x"))).id()
            gated.awaitStatus(own, JobStatus.Running)
            val listed = Volume(internal.volume, "Internal storage", Volume.Kind.Internal)

            volumes.mount(listed.copy(access = Volume.Access.NeedsGrant), provider)

            kit.waitFor { gated.state(own).let { it.status == JobStatus.Paused && it.error == VOLUME_GONE } }
        }

    @Test
    fun `a card that is swapped before the queue can act still pauses its jobs`() =
        runBlocking<Unit> {
            val swapped =
                object : VolumeRepository by volumes {
                    override fun observeSettledVolumes() = flowOf(listOf(card), emptyList(), listOf(card))
                }
            val id = kit.saved(copy(source, to = sd), JobStatus.Paused)

            val watching = kit.queue(runners, swapped)

            kit.waitFor { watching.observe().value.any { it.id == id && it.error == VOLUME_GONE } }
        }

    @Test
    fun `a card that is not known yet at start does not pause its jobs`() =
        runBlocking<Unit> {
            volumes.unmount(sd.volume)
            val cardsKnown = volumes.startWithoutCards()
            memory.putFile(source, data, OLD)
            val id = kit.saved(copy(source, to = sd), JobStatus.Queued)

            val started = kit.queue(runners, volumes)
            started.awaitSavedJobs()
            delay(200) // time for a wrong pause: nothing else shows that the queue has seen the first list
            assertNull(started.state(id).error)
            volumes.mount(card, provider)
            cardsKnown.complete(Unit)

            started.awaitStatus(id, JobStatus.Done)
        }

    @Test
    fun `pulling the card again stops asking about it`() =
        runBlocking<Unit> {
            val guessed = card.copy(matchedByCapacity = true)
            volumes.mount(guessed, provider)
            memory.putFile(source, data, OLD)
            val id = kit.saved(copy(source, to = sd), JobStatus.Paused)
            queue.resume(id)
            kit.waitFor { queue.state(id).needsVolumeConfirmation }

            volumes.unmount(sd.volume)

            kit.waitFor { !queue.state(id).needsVolumeConfirmation }
            assertEquals(VOLUME_GONE, queue.state(id).error)
        }

    @Test
    fun `a copy to a pulled card goes on when the card is back`() =
        runBlocking<Unit> {
            val id = pullMidCopy(copy(source, to = sd))
            assertEquals(JobStatus.Paused, queue.statusOf(id))

            volumes.mount(card, provider)
            queue.resume(id)
            queue.awaitStatus(id, JobStatus.Done)

            assertArrayEquals(data, memory.bytesOf(sd.child("a.bin")))
            assertEquals(emptyList<Any>(), kit.database.jobs().records(id.value))
            assertNull(queue.state(id).error)
        }

    @Test
    fun `a file on a pulled destination starts over, as its last bytes may not have reached the card`() =
        runBlocking<Unit> {
            val id = pullMidCopy(copy(source, to = sd))
            provider.readOffsets.clear()

            volumes.mount(card, provider)
            queue.resume(id)
            queue.awaitStatus(id, JobStatus.Done)

            assertEquals(listOf(0L), provider.readOffsets.toList())
        }

    @Test
    fun `stopping a resumed job before its file starts over still checks the card next time`() =
        runBlocking<Unit> {
            val id = pullMidCopy(copy(source, to = sd))
            provider.readOffsets.clear()
            volumes.mount(card, provider)
            val checking = CompletableDeferred<Unit>()
            provider.beforeStat = {
                checking.complete(Unit)
                awaitCancellation()
            }

            queue.resume(id)
            checking.await()
            queue.pause(id)
            queue.awaitStatus(id, JobStatus.Paused)

            provider.beforeStat = null
            queue.resume(id)
            queue.awaitStatus(id, JobStatus.Done)
            assertEquals(listOf(0L), provider.readOffsets.toList())
        }

    @Test
    fun `a copy whose temp file the pull lost starts over once the user confirms the card`() =
        runBlocking<Unit> {
            val id = pullMidCopy(copy(source, to = sd))
            memory.delete(sd.child(".hemisphere-part-${id.value}-1"))
            volumes.mount(card, provider)

            queue.resume(id)
            kit.waitFor { queue.state(id).needsVolumeConfirmation }
            assertNull(memory.bytesOf(sd.child("a.bin")))

            queue.resume(id, sameVolume = true)
            queue.awaitStatus(id, JobStatus.Done)
            assertArrayEquals(data, memory.bytesOf(sd.child("a.bin")))
        }

    @Test
    fun `a trash job on a pulled card pauses and still claims its item`() =
        runBlocking<Unit> {
            memory.putFile(sd.child("a"), data)
            volumes.mount(card.copy(capabilities = provider.capabilities), provider)
            memory.failNext(FsCall.Move, FsError.Io("pulled"))
            failRootStatAfterFirst(FsCall.Move)

            val id = queue.enqueue(JobRequest(JobKind.Trash, listOf(sd.child("a")))).id()
            queue.awaitStatus(id, JobStatus.Paused)

            assertEquals(VOLUME_GONE, queue.state(id).error)
            assertNotNull(kit.row(id).tempPath)
            assertEquals(emptyList<Any>(), kit.database.jobs().records(id.value))
        }

    @Test
    fun `a file from a pulled source card continues where it stopped`() =
        runBlocking<Unit> {
            memory.putFile(sd.child("a.bin"), data, OLD)
            val id = pullMidCopy(copy(sd.child("a.bin"), to = internal))
            provider.readOffsets.clear()

            volumes.mount(card, provider)
            queue.resume(id)
            queue.awaitStatus(id, JobStatus.Done)

            assertTrue(provider.readOffsets.single() > 0)
            assertArrayEquals(data, memory.bytesOf(internal.child("a.bin")))
        }

    @Test
    fun `resuming while the card is still out pauses again`() =
        runBlocking<Unit> {
            val id = pullMidCopy(copy(source, to = sd))

            queue.resume(id)

            kit.waitFor { queue.state(id).let { it.status == JobStatus.Paused && it.error == VOLUME_GONE } }
        }

    @Test
    fun `another card with the same id and a changed source does not resume`() =
        runBlocking<Unit> {
            memory.putFile(sd.child("a.bin"), data, OLD)
            val id = pullMidCopy(copy(sd.child("a.bin"), to = internal))
            val otherCard = InMemoryProvider(clock = { OLD })
            otherCard.putFile(sd.child("a.bin"), ByteArray(40) { 9 }, OLD.plusSeconds(60))

            volumes.mount(card, otherCard)
            queue.resume(id)

            kit.waitFor { queue.state(id).error == VOLUME_GONE && otherCard.callCount(FsCall.Stat) > 0 }
            assertEquals(JobStatus.Paused.name, kit.row(id).status)
            assertEquals(0, otherCard.callCount(FsCall.OpenRead))
            assertNull(memory.bytesOf(internal.child("a.bin")))
        }

    @Test
    fun `another card with the same id and no temp file is not written to`() =
        runBlocking<Unit> {
            val id = pullMidCopy(copy(source, to = sd))
            val otherCard = InMemoryProvider()

            volumes.mount(card, otherCard)
            queue.resume(id)

            kit.waitFor { queue.state(id).error == VOLUME_GONE && otherCard.callCount(FsCall.Stat) > 0 }
            assertEquals(JobStatus.Paused.name, kit.row(id).status)
            assertEquals(0, otherCard.callCount(FsCall.OpenWrite))
        }

    @Test
    fun `a job the system killed with the card starts its file over, though nothing about it was saved`() =
        runBlocking<Unit> {
            val id = pullMidCopy(copy(source, to = sd))
            kit.close()
            provider.readOffsets.clear()
            volumes.mount(card, provider)
            kit.database.jobs().setStatus(id.value, JobStatus.Running.name)

            val restarted = kit.queue(runners, volumes)
            restarted.awaitStatus(id, JobStatus.Paused)
            restarted.resume(id)
            restarted.awaitStatus(id, JobStatus.Done)

            assertEquals(listOf(0L), provider.readOffsets.toList())
        }

    @Test
    fun `a full card says so when the file it was pulled in no longer fits`() =
        runBlocking<Unit> {
            val id = pullMidCopy(copy(source, to = sd))
            volumes.mount(card, provider)
            memory.setCapacity(sd.volume, 1)
            val noSpace = describe(FsError.NoSpace)

            repeat(2) {
                queue.resume(id)
                kit.waitFor {
                    queue.state(id).let {
                        it.status == JobStatus.Paused &&
                            it.error == noSpace
                    }
                }
                assertFalse(queue.state(id).needsVolumeConfirmation)
            }
        }

    @Test
    fun `the check still runs when the app restarts between the resume and the start`() =
        runBlocking<Unit> {
            memory.putFile(sd.child("a.bin"), data, OLD)
            val id = pullMidCopy(copy(sd.child("a.bin"), to = internal))
            kit.close()
            memory.putFile(sd.child("a.bin"), data, OLD.plusSeconds(60))
            volumes.mount(card, provider)
            kit.database.jobs().setStatus(id.value, JobStatus.Queued.name, VOLUME_GONE)

            val restarted = kit.queue(runners, volumes)

            restarted.awaitStatus(id, JobStatus.Paused)
            assertEquals(VOLUME_GONE, restarted.state(id).error)
        }

    @Test
    fun `a volume matched by capacity asks the user before it resumes`() =
        runBlocking<Unit> {
            val guessed = card.copy(matchedByCapacity = true)
            volumes.mount(guessed, provider)
            val id = pullMidCopy(copy(source, to = sd))
            volumes.mount(guessed, provider)
            assertFalse(queue.state(id).needsVolumeConfirmation)

            queue.resume(id)
            kit.waitFor { queue.state(id).needsVolumeConfirmation }
            assertEquals(JobStatus.Paused, queue.statusOf(id))
            assertNull(memory.bytesOf(sd.child("a.bin")))

            queue.resume(id, sameVolume = true)
            queue.awaitStatus(id, JobStatus.Done)
            assertFalse(queue.state(id).needsVolumeConfirmation)
            assertArrayEquals(data, memory.bytesOf(sd.child("a.bin")))
        }

    @Test
    fun `a volume matched by capacity asks again after the app restarts`() =
        runBlocking<Unit> {
            memory.putFile(source, data, OLD)
            volumes.mount(card.copy(matchedByCapacity = true), provider)
            val id = kit.saved(copy(source, to = sd), JobStatus.Paused)

            queue.resume(id)

            kit.waitFor { queue.state(id).needsVolumeConfirmation }
        }

    @Test
    fun `a write that fails before the system reports the card gone pauses and records nothing`() =
        runBlocking<Unit> {
            memory.putFile(source, data, OLD)
            memory.failNextStream(StreamFault.Write)
            provider.afterFirstRead = {
                Thread {
                    Thread.sleep(REPORT_DELAY_MS)
                    volumes.unmount(sd.volume)
                }.start()
            }

            val id = queue.enqueue(copy(source, to = sd)).id()

            kit.waitFor { queue.state(id).let { it.status == JobStatus.Paused && it.error == VOLUME_GONE } }
            assertEquals(emptyList<Any>(), kit.database.jobs().records(id.value))
            assertEquals(null, kit.row(id).cursorLastItem)
        }

    @Test
    fun `a delete on a pulled card pauses, and asks about the card before it deletes`() =
        runBlocking<Unit> {
            memory.putFile(sd.child("a"), data)
            memory.putFile(sd.child("b"), data)
            memory.failNext(FsCall.Delete, FsError.NotFound)
            memory.failNext(FsCall.Stat, FsError.NotFound)

            val id = queue.enqueue(delete(sd.child("a"), sd.child("b"))).id()
            queue.awaitStatus(id, JobStatus.Paused)
            assertEquals(VOLUME_GONE, queue.state(id).error)
            assertNull(kit.row(id).cursorLastItem)

            queue.resume(id)
            kit.waitFor { queue.state(id).needsVolumeConfirmation }
            assertNotNull(memory.bytesOf(sd.child("a")))

            queue.resume(id, sameVolume = true)
            queue.awaitStatus(id, JobStatus.Done)
            assertNull(memory.bytesOf(sd.child("a")))
        }

    @Test
    fun `a move whose source card is pulled before the delete deletes it once the card is back`() =
        runBlocking<Unit> {
            memory.putFile(sd.child("a.bin"), data, OLD)
            memory.failNext(FsCall.Delete, FsError.Io("pulled"))
            failRootStatAfterFirst(FsCall.Delete)
            val id = queue.enqueue(JobRequest(JobKind.Move, listOf(sd.child("a.bin")), internal)).id()
            queue.awaitStatus(id, JobStatus.Paused)
            assertArrayEquals(data, memory.bytesOf(sd.child("a.bin")))

            queue.resume(id)
            queue.awaitStatus(id, JobStatus.Done)

            assertArrayEquals(data, memory.bytesOf(internal.child("a.bin")))
            assertNull(memory.bytesOf(sd.child("a.bin")))
            assertEquals(
                listOf(RecordType.UndoStep.name),
                kit.database
                    .jobs()
                    .records(id.value)
                    .map { it.type },
            )
        }

    private fun failRootStatAfterFirst(call: FsCall) {
        provider.beforeStat = { path ->
            if (path == sd && memory.callCount(call) == 1) memory.failNext(FsCall.Stat, FsError.NotFound)
        }
    }

    private suspend fun pullMidCopy(request: JobRequest): JobId {
        if (request.roots.single() == source) memory.putFile(source, data, OLD)
        val gate = ReadGate(HELD_AT)
        provider.gate = gate
        val id = queue.enqueue(request).id()
        gate.reached.await()
        val listedAfterIt =
            request.copy(
                roots = request.roots.map { it.parent().child("later") },
                destination = request.destination?.child("later"),
            )
        val pausedAfterIt = queue.enqueue(listedAfterIt).id()
        volumes.unmount(sd.volume)
        kit.waitFor { queue.state(pausedAfterIt).error == VOLUME_GONE }
        gate.release()
        kit.waitFor { kit.row(id).let { it.status == JobStatus.Paused.name && it.error == VOLUME_GONE } }
        queue.awaitStatus(id, JobStatus.Paused) // shown a moment after it is saved
        return id
    }

    private fun JobQueue.state(id: JobId) = observe().value.first { it.id == id }

    private companion object {
        const val CHUNK = 4
        const val CHECKPOINT = 8L
        const val HELD_AT = 20L
        const val REPORT_DELAY_MS = 100L
        val OLD: Instant = Instant.parse("2020-01-02T03:04:05Z")
        val internal: FsPath = FsPath.root(VolumeId("internal"))
        val sd: FsPath = FsPath.root(VolumeId("sd"))
        val source: FsPath = internal.child("a.bin")
        val card = Volume(sd.volume, "SD card", Volume.Kind.SdCard)
    }
}
