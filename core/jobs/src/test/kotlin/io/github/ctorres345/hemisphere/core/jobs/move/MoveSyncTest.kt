package io.github.ctorres345.hemisphere.core.jobs.move

import io.github.ctorres345.hemisphere.core.jobs.move.MoveTestKit.Companion.OLD
import io.github.ctorres345.hemisphere.core.jobs.move.MoveTestKit.Companion.bytes
import io.github.ctorres345.hemisphere.core.jobs.move.MoveTestKit.Companion.internal
import io.github.ctorres345.hemisphere.core.jobs.move.MoveTestKit.Companion.moveRequest
import io.github.ctorres345.hemisphere.core.jobs.move.MoveTestKit.Companion.sd
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.JobStatus
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A move across volumes has the copy's folder synced before it deletes the source, so a power cut never
 * leaves the source's removal on one volume without the copy's name on the other (HEM-96).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MoveSyncTest {
    private val kit = MoveTestKit()
    private val roms = sd.child("ROMs")
    private val games = internal.child("Games")
    private val moved = games.child("ROMs")
    private val first = bytes(12)
    private val second = bytes(40, seed = 3)

    @After
    fun tearDown() = kit.close()

    private fun seedTwoFiles() {
        kit.memory.putFile(roms.child("a.bin"), first, OLD)
        kit.memory.putFile(roms.child("sub").child("b.bin"), second, OLD)
        kit.memory.addFolder(games)
    }

    @Test
    fun `the copy's folder is synced before each source is deleted`() =
        runBlocking<Unit> {
            seedTwoFiles()

            val (_, status) = kit.moveAndWait(moveRequest(games, roms))

            assertEquals(JobStatus.Done, status)
            val calls = kit.provider.syncsAndDeletes
            for ((folder, source) in listOf(
                moved to roms.child("a.bin"),
                moved.child("sub") to roms.child("sub").child("b.bin"),
            )) {
                val synced = calls.indexOf("sync $folder")
                val deleted = calls.indexOf("delete $source")
                assertTrue("$source was deleted", deleted >= 0)
                assertTrue("$folder was synced before $source was deleted: $calls", synced in 0 until deleted)
            }
        }

    @Test
    fun `a folder that cannot be synced does not keep the source`() =
        runBlocking<Unit> {
            seedTwoFiles()
            kit.provider.syncError = FsError.Io("sync failed")

            val (id, status) = kit.moveAndWait(moveRequest(games, roms))

            assertEquals(JobStatus.Done, status)
            assertArrayEquals(first, kit.memory.bytesOf(moved.child("a.bin")))
            assertArrayEquals(second, kit.memory.bytesOf(moved.child("sub").child("b.bin")))
            assertNull(kit.entry(roms))
            assertTrue(kit.records(id).none { it.type == "SourceKept" || it.type == "Failure" })
        }
}
