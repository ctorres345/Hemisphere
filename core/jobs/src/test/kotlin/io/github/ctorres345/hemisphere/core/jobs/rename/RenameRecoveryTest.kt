package io.github.ctorres345.hemisphere.core.jobs.rename

import io.github.ctorres345.hemisphere.core.fs.testing.InMemoryProvider
import io.github.ctorres345.hemisphere.core.jobs.awaitStatus
import io.github.ctorres345.hemisphere.core.jobs.rename.RenameTestKit.Companion.DATA
import io.github.ctorres345.hemisphere.core.jobs.waitFor
import io.github.ctorres345.hemisphere.core.model.Capabilities
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.JobStatus
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.model.VolumeLimits
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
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
    private val kit = RenameTestKit(caseInsensitive = true)
    private val entry = kit.root.child("a.txt")

    @After
    fun tearDown() = kit.close()

    @Test
    fun `a rename killed between its steps finishes on the next mount`() =
        runBlocking<Unit> {
            val temp = kit.root.child(".hemisphere-rename-1")
            kit.memory.putFile(temp, DATA)
            val id = kit.savedRename(kit.rename(entry, "A.txt"), JobStatus.Running, temp)

            kit.recovery.recover(RenameTestKit.VOLUME)

            assertEquals(JobStatus.Done, kit.awaitEnd(id))
            assertEquals(listOf("A.txt"), kit.names())
            assertArrayEquals(DATA, kit.memory.bytesOf(kit.root.child("A.txt")))
        }

    @Test
    fun `a rename killed before its first step starts again on the next mount`() =
        runBlocking<Unit> {
            kit.memory.putFile(entry, DATA)
            val temp = kit.root.child(".hemisphere-rename-1")
            val id = kit.savedRename(kit.rename(entry, "A.txt"), JobStatus.Running, temp)

            kit.recovery.recover(RenameTestKit.VOLUME)

            assertEquals(JobStatus.Done, kit.awaitEnd(id))
            assertEquals(listOf("A.txt"), kit.names())
        }

    @Test
    fun `a rename killed after its second step ends Done on the next mount`() =
        runBlocking<Unit> {
            kit.memory.putFile(kit.root.child("A.txt"), DATA)
            val temp = kit.root.child(".hemisphere-rename-1")
            val id = kit.savedRename(kit.rename(entry, "A.txt"), JobStatus.Running, temp)

            kit.recovery.recover(RenameTestKit.VOLUME)

            assertEquals(JobStatus.Done, kit.awaitEnd(id))
            assertEquals(listOf("A.txt"), kit.names())
        }

    @Test
    fun `a finished rename whose temp is still there becomes Recovered`() =
        runBlocking<Unit> {
            val temp = kit.root.child(".hemisphere-rename-1")
            kit.memory.putFile(temp, DATA)
            val id = kit.savedRename(kit.rename(entry, "A.txt"), JobStatus.Failed, temp)

            kit.recovery.recover(RenameTestKit.VOLUME)

            assertEquals(listOf("Recovered ${id.value}"), kit.names())
            assertArrayEquals(DATA, kit.memory.bytesOf(kit.root.child("Recovered ${id.value}")))
            assertEquals(null, kit.jobs.row(id).tempPath)
        }

    @Test
    fun `Recovered gets a suffix when the name is taken`() =
        runBlocking<Unit> {
            val temp = kit.root.child(".hemisphere-rename-1")
            kit.memory.putFile(temp, DATA)
            kit.memory.putFile(kit.root.child("Recovered 1"), byteArrayOf(9))
            val id = kit.savedRename(kit.rename(entry, "A.txt"), JobStatus.Cancelled, temp)

            kit.recovery.recover(RenameTestKit.VOLUME)

            assertEquals(listOf("Recovered ${id.value}", "Recovered ${id.value} (2)"), kit.names())
            assertArrayEquals(DATA, kit.memory.bytesOf(kit.root.child("Recovered ${id.value} (2)")))
        }

    @Test
    fun `a killed rename whose new name was taken meanwhile ends Failed and is Recovered on the next mount`() =
        runBlocking<Unit> {
            val temp = kit.root.child(".hemisphere-rename-1")
            kit.memory.putFile(temp, DATA)
            kit.provider.failRenamesTo += listOf("A.txt", "a.txt")
            val id = kit.savedRename(kit.rename(entry, "A.txt"), JobStatus.Running, temp)

            kit.recovery.recover(RenameTestKit.VOLUME)
            assertEquals(JobStatus.Failed, kit.awaitEnd(id))
            kit.recovery.recover(RenameTestKit.VOLUME)

            assertEquals(listOf("Recovered ${id.value}"), kit.names())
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
            MountScan({ kit.volumes }, { kit.recovery }, Dispatchers.IO).start()

            kit.volumes.mount(
                Volume(card, "Card", Volume.Kind.SdCard, VolumeLimits.EXFAT, Capabilities()),
                cardMemory,
            )

            kit.jobs.waitFor { kit.jobs.row(id).tempPath == null }
            assertArrayEquals(DATA, cardMemory.bytesOf(cardRoot.child("Recovered ${id.value}")))
        }
}
