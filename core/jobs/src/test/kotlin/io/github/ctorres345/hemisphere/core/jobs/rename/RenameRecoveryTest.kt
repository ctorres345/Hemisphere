package io.github.ctorres345.hemisphere.core.jobs.rename

import io.github.ctorres345.hemisphere.core.fs.testing.FsCall
import io.github.ctorres345.hemisphere.core.fs.testing.InMemoryProvider
import io.github.ctorres345.hemisphere.core.jobs.MountScan
import io.github.ctorres345.hemisphere.core.jobs.awaitStatus
import io.github.ctorres345.hemisphere.core.jobs.rename.RenameTestKit.Companion.DATA
import io.github.ctorres345.hemisphere.core.jobs.waitFor
import io.github.ctorres345.hemisphere.core.model.Capabilities
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.JobId
import io.github.ctorres345.hemisphere.core.model.JobStatus
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.model.VolumeLimits
import io.github.ctorres345.hemisphere.core.model.decodeFsPath
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A case-only rename killed between its steps finishes when its volume mounts; one that cannot
 * finish becomes `Recovered <job>`, so the user's file never stays hidden (HEM-17).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RenameRecoveryTest {
    private var kit = RenameTestKit(caseInsensitive = true)
    private val entry get() = kit.root.child("a.txt")

    @After
    fun tearDown() = kit.close()

    @Test
    fun `a rename killed between its steps finishes on the next mount`() =
        runBlocking<Unit> {
            val temp = kit.root.child(".hemisphere-rename-1")
            kit.memory.putFile(temp, DATA)
            val id = kit.savedRename(kit.rename(entry, "A.txt"), JobStatus.Running, temp)

            kit.recovery.onMount(RenameTestKit.VOLUME)

            assertEquals(JobStatus.Done, kit.awaitEnd(id))
            assertEquals(listOf("A.txt"), kit.names())
            assertArrayEquals(DATA, kit.memory.bytesOf(kit.root.child("A.txt")))
        }

    @Test
    fun `a killed rename finishes on a volume that folds case without saying so`() =
        runBlocking<Unit> {
            kit.close()
            kit = RenameTestKit(foldsUnannounced = true)
            val temp = kit.root.child(".hemisphere-rename-1")
            kit.memory.putFile(temp, DATA)
            val id = kit.savedRename(kit.rename(entry, "A.txt"), JobStatus.Running, temp)

            kit.recovery.onMount(RenameTestKit.VOLUME)

            assertEquals(JobStatus.Done, kit.awaitEnd(id))
            assertEquals(listOf("A.txt"), kit.names())
        }

    @Test
    fun `a rename killed before its first step starts again on the next mount`() =
        runBlocking<Unit> {
            kit.memory.putFile(entry, DATA)
            val temp = kit.root.child(".hemisphere-rename-1")
            val id = kit.savedRename(kit.rename(entry, "A.txt"), JobStatus.Running, temp)

            kit.recovery.onMount(RenameTestKit.VOLUME)

            assertEquals(JobStatus.Done, kit.awaitEnd(id))
            assertEquals(listOf("A.txt"), kit.names())
            assertFalse("A.txt" in kit.provider.asked)
        }

    @Test
    fun `a rename killed after its second step ends Done on the next mount`() =
        runBlocking<Unit> {
            kit.memory.putFile(kit.root.child("A.txt"), DATA)
            val temp = kit.root.child(".hemisphere-rename-1")
            val id = kit.savedRename(kit.rename(entry, "A.txt"), JobStatus.Running, temp)

            kit.recovery.onMount(RenameTestKit.VOLUME)

            assertEquals(JobStatus.Done, kit.awaitEnd(id))
            assertEquals(listOf("A.txt"), kit.names())
        }

    @Test
    fun `a failed rename whose temp is still there gets its new name on the next mount`() =
        runBlocking<Unit> {
            val temp = kit.root.child(".hemisphere-rename-1")
            kit.memory.putFile(temp, DATA)
            val id = kit.savedRename(kit.rename(entry, "A.txt"), JobStatus.Failed, temp)

            kit.recovery.onMount(RenameTestKit.VOLUME)

            assertEquals(listOf("A.txt"), kit.names())
            assertEquals(null, kit.jobs.row(id).tempPath)
        }

    @Test
    fun `a finished rename whose names are both taken becomes Recovered`() =
        runBlocking<Unit> {
            val temp = kit.root.child(".hemisphere-rename-1")
            kit.memory.putFile(temp, DATA)
            kit.provider.failRenamesTo += listOf("A.txt", "a.txt")
            val id = kit.savedRename(kit.rename(entry, "A.txt"), JobStatus.Failed, temp)

            kit.recovery.onMount(RenameTestKit.VOLUME)

            assertEquals(listOf("Recovered ${id.value}"), kit.names())
            assertArrayEquals(DATA, kit.memory.bytesOf(kit.root.child("Recovered ${id.value}")))
            assertEquals(null, kit.jobs.row(id).tempPath)
        }

    @Test
    fun `a temp whose folder was moved away keeps its record`() =
        runBlocking<Unit> {
            val temp = kit.root.child("Games").child(".hemisphere-rename-1")
            kit.memory.putFile(temp, DATA)
            val id =
                kit.savedRename(
                    kit.rename(kit.root.child("Games").child("a.txt"), "A.txt"),
                    JobStatus.Failed,
                    temp,
                )
            kit.memory.rename(kit.root.child("Games"), "Old games")

            kit.recovery.onMount(RenameTestKit.VOLUME)

            assertEquals(temp, (decodeFsPath(checkNotNull(kit.jobs.row(id).tempPath)) as FsResult.Ok).value)
        }

    @Test
    fun `Recovered gets a suffix when the name is taken`() =
        runBlocking<Unit> {
            val temp = kit.root.child(".hemisphere-rename-1")
            kit.memory.putFile(temp, DATA)
            kit.memory.putFile(kit.root.child("Recovered 1"), byteArrayOf(9))
            kit.provider.failRenamesTo += listOf("A.txt", "a.txt")
            val id = kit.savedRename(kit.rename(entry, "A.txt"), JobStatus.Failed, temp)

            kit.recovery.onMount(RenameTestKit.VOLUME)

            assertEquals(listOf("Recovered ${id.value}", "Recovered ${id.value} (2)"), kit.names())
            assertArrayEquals(DATA, kit.memory.bytesOf(kit.root.child("Recovered ${id.value} (2)")))
        }

    @Test
    fun `a killed rename whose names are both taken meanwhile ends Failed as Recovered`() =
        runBlocking<Unit> {
            val temp = kit.root.child(".hemisphere-rename-1")
            kit.memory.putFile(temp, DATA)
            kit.provider.failRenamesTo += listOf("A.txt", "a.txt")
            val id = kit.savedRename(kit.rename(entry, "A.txt"), JobStatus.Running, temp)

            kit.recovery.onMount(RenameTestKit.VOLUME)

            assertEquals(JobStatus.Failed, kit.awaitEnd(id))
            assertEquals(listOf("Recovered ${id.value}"), kit.names())
        }

    @Test
    fun `clearing finished jobs keeps a rename whose temp is still hidden until the mount scan`() =
        runBlocking<Unit> {
            val temp = kit.root.child(".hemisphere-rename-1")
            kit.memory.putFile(temp, DATA)
            val id = kit.savedRename(kit.rename(entry, "A.txt"), JobStatus.Failed, temp)

            kit.queue.clearFinished()
            assertEquals(
                listOf(id),
                kit.queue
                    .observe()
                    .value
                    .map { it.id },
            )

            kit.recovery.onMount(RenameTestKit.VOLUME)
            kit.queue.clearFinished()
            assertEquals(
                emptyList<JobId>(),
                kit.queue
                    .observe()
                    .value
                    .map { it.id },
            )
            assertEquals(listOf("A.txt"), kit.names())
        }

    @Test
    fun `a cancelled rename whose temp is still there gets its old name back`() =
        runBlocking<Unit> {
            val temp = kit.root.child(".hemisphere-rename-1")
            kit.memory.putFile(temp, DATA)
            val id = kit.savedRename(kit.rename(entry, "A.txt"), JobStatus.Cancelled, temp)

            kit.recovery.onMount(RenameTestKit.VOLUME)

            assertEquals(listOf("a.txt"), kit.names())
            assertEquals(null, kit.jobs.row(id).tempPath)
        }

    @Test
    fun `a temp the volume cannot read keeps its record for the next mount`() =
        runBlocking<Unit> {
            val temp = kit.root.child(".hemisphere-rename-1")
            kit.memory.putFile(temp, DATA)
            val id = kit.savedRename(kit.rename(entry, "A.txt"), JobStatus.Failed, temp)
            kit.memory.failNext(FsCall.Stat, FsError.Io("card busy"))

            kit.recovery.onMount(RenameTestKit.VOLUME)

            assertEquals(listOf(".hemisphere-rename-1"), kit.names())
            assertEquals(temp, (decodeFsPath(checkNotNull(kit.jobs.row(id).tempPath)) as FsResult.Ok).value)
            kit.recovery.onMount(RenameTestKit.VOLUME)
            assertEquals(listOf("A.txt"), kit.names())
        }

    @Test
    fun `a finished job's temp ref that now names another job's temp is left alone`() =
        runBlocking<Unit> {
            kit.close()
            kit = RenameTestKit(caseInsensitive = true, idAddressed = true)
            val a = kit.root.child("a.txt")
            kit.memory.putFile(a, DATA)
            val ref = (kit.memory.stat(a) as FsResult.Ok).value.ref
            val staleTempOfFailedJob = kit.root.child(".hemisphere-rename-1", ref)
            val failed = kit.savedRename(kit.rename(a, "A.txt"), JobStatus.Failed, staleTempOfFailedJob)
            kit.memory.rename(a, ".hemisphere-rename-2")
            val temp2 = kit.root.child(".hemisphere-rename-2", ref)
            val killed = kit.savedRename(kit.rename(a, "A.txt"), JobStatus.Running, temp2)

            kit.recovery.onMount(RenameTestKit.VOLUME)

            assertEquals(JobStatus.Done, kit.awaitEnd(killed))
            assertEquals(listOf("A.txt"), kit.names())
            assertEquals(null, kit.jobs.row(failed).tempPath)
        }

    @Test
    fun `cancelling a rename paused between its steps puts the old name back`() =
        runBlocking<Unit> {
            val temp = kit.root.child(".hemisphere-rename-1")
            kit.memory.putFile(temp, DATA)
            val id = kit.savedRename(kit.rename(entry, "A.txt"), JobStatus.Paused, temp)

            kit.queue.cancel(id)

            kit.queue.awaitStatus(id, JobStatus.Cancelled)
            kit.jobs.waitFor { kit.names() == listOf("a.txt") }
            kit.jobs.waitFor { kit.jobs.row(id).tempPath == null }
        }

    @Test
    fun `a pause while a resumed rename waits for its lock still finishes it`() =
        runBlocking<Unit> {
            val temp = kit.root.child(".hemisphere-rename-1")
            kit.memory.putFile(temp, DATA)
            val id = kit.savedRename(kit.rename(entry, "A.txt"), JobStatus.Paused, temp)
            val locked = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val holder =
                launch(Dispatchers.IO) {
                    kit.locks.withVolumes(setOf(RenameTestKit.VOLUME)) {
                        locked.complete(Unit)
                        release.await()
                    }
                }
            locked.await()

            kit.queue.resume(id)
            kit.queue.awaitStatus(id, JobStatus.Running)
            kit.queue.pause(id)
            release.complete(Unit)
            holder.join()

            kit.jobs.waitFor { kit.names() == listOf("A.txt") }
        }

    @Test
    fun `the mount scan tries again while the volume cannot read a temp`() =
        runBlocking<Unit> {
            val temp = kit.root.child(".hemisphere-rename-1")
            kit.memory.putFile(temp, DATA)
            val id = kit.savedRename(kit.rename(entry, "A.txt"), JobStatus.Failed, temp)
            kit.memory.failNext(FsCall.Stat, FsError.Io("card busy"))

            MountScan({ kit.volumes }, { setOf(kit.recovery) }, Dispatchers.IO).apply { retryMs = 10 }.start()

            kit.jobs.waitFor { kit.jobs.row(id).tempPath == null }
            assertEquals(listOf("A.txt"), kit.names())
        }

    @Test
    fun `the mount scan runs when a volume is added`() =
        runBlocking<Unit> {
            val card = VolumeId("card")
            val cardRoot = FsPath.root(card, caseInsensitive = true)
            val cardMemory = InMemoryProvider(caseInsensitive = true)
            val temp = cardRoot.child(".hemisphere-rename-1")
            cardMemory.putFile(temp, DATA)
            val id = kit.savedRename(kit.rename(cardRoot.child("a.txt"), "A.txt"), JobStatus.Failed, temp)
            MountScan({ kit.volumes }, { setOf(kit.recovery) }, Dispatchers.IO).start()

            kit.volumes.mount(
                Volume(card, "Card", Volume.Kind.SdCard, VolumeLimits.EXFAT, Capabilities()),
                cardMemory,
            )

            kit.jobs.waitFor { kit.jobs.row(id).tempPath == null }
            assertArrayEquals(DATA, cardMemory.bytesOf(cardRoot.child("A.txt")))
        }
}
