package io.github.ctorres345.hemisphere.core.jobs.trash

import io.github.ctorres345.hemisphere.core.fs.testing.FsCall
import io.github.ctorres345.hemisphere.core.jobs.MountScan
import io.github.ctorres345.hemisphere.core.jobs.MountTask
import io.github.ctorres345.hemisphere.core.jobs.db.toEntity
import io.github.ctorres345.hemisphere.core.jobs.waitFor
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobRequest
import io.github.ctorres345.hemisphere.core.model.JobStatus
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.model.encode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog
import java.io.IOException
import java.time.LocalDateTime
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/** Old Trash items clear themselves, but never on a clock that cannot be right (HEM-51). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TrashRetentionTest {
    private val kit = TrashTestKit()

    @After
    fun tearDown() = kit.close()

    private val now = TrashTestKit.NOW

    private fun retention(keepDays: suspend () -> Int = { 30 }) =
        TrashRetention(kit.jobs.database, kit.support, kit.locks, keepDays) { now }

    @Test
    fun `only items older than the limit go, with their rows`() =
        runBlocking<Unit> {
            kit.trashed("oldenough001", "a.txt", deletedAt = now.minusDays(30).minusSeconds(1))
            kit.trashed(
                "oldenough002",
                "x",
                TrashInfo(listOf("a"), now.minusDays(90)).text().replace("Path=a", "Path=/a"),
            )
            kit.trashed("thirtydays01", "b.txt", deletedAt = now.minusDays(30))
            kit.trashed("yesterday001", "c.txt", deletedAt = now.minusDays(1))
            kit.trashed("nodateatall1", "d.txt", "broken")
            kit.scan.onMount(kit.root.volume)

            assertTrue(retention().onMount(kit.root.volume))

            kit.assertInTrash("nodateatall1", "thirtydays01", "yesterday001")
            assertEquals(
                listOf("nodateatall1", "thirtydays01", "yesterday001"),
                kit.jobs.database
                    .trash()
                    .onVolume(kit.root.volume.value)
                    .map { it.trashName },
            )
        }

    @Test
    fun `the limit is the saved setting, and nothing goes when it cannot be read`() =
        runBlocking<Unit> {
            kit.trashed("fortydays001", "a.txt", deletedAt = now.minusDays(40))

            assertTrue(retention { 90 }.onMount(kit.root.volume))
            assertTrue(runCatching { retention { throw IOException("disk") }.onMount(kit.root.volume) }.isFailure)
            kit.assertInTrash("fortydays001")

            assertTrue(retention { 7 }.onMount(kit.root.volume))
            kit.assertInTrash()
        }

    @Test
    fun `items unfinished jobs claim are skipped`() =
        runBlocking<Unit> {
            val old = now.minusDays(60)
            val ids =
                listOf("claimtrash01", "claimrestor1", "claimdelete1", "claimempty01", "claimreplac1", "finishedjob1")
            ids.forEach { kit.trashed(it, "a.txt", deletedAt = old) }
            kit.claimingJob(kit.trash.infoFile("claimtrash01"))

            suspend fun save(
                request: JobRequest,
                status: JobStatus = JobStatus.Paused,
                replacing: String? = null,
            ) = kit.jobs.database.jobs().insert(
                request.toEntity().copy(
                    status = status.name,
                    cursorReplacing = replacing,
                    cursorTarget = replacing?.let { kit.root.child("a.txt").encode() },
                ),
            )
            save(JobRequest(JobKind.Restore, listOf(kit.trash.idFolder("claimrestor1"))))
            save(JobRequest(JobKind.DeleteFromTrash, listOf(kit.trash.idFolder("claimdelete1"))), JobStatus.Queued)
            save(JobRequest(JobKind.DeleteFromTrash, listOf(kit.trash.folder), options = "claimempty01"))
            save(JobRequest(JobKind.Copy, listOf(kit.root.child("b")), kit.root), replacing = "claimreplac1")
            save(JobRequest(JobKind.Restore, listOf(kit.trash.idFolder("finishedjob1"))), JobStatus.Cancelled)

            assertTrue(retention().onMount(kit.root.volume))

            kit.assertInTrash("claimdelete1", "claimempty01", "claimreplac1", "claimrestor1", "claimtrash01")
        }

    @Test
    fun `one date in the future stops the whole run and says why in the log`() =
        runBlocking<Unit> {
            kit.trashed("oldenough001", "a.txt", deletedAt = now.minusDays(90))
            kit.trashed("fromtomorrow", "b.txt", deletedAt = now.plusDays(1))

            assertTrue(retention().onMount(kit.root.volume))

            kit.assertInTrash("fromtomorrow", "oldenough001")
            assertTrue(
                ShadowLog
                    .getLogsForTag("HemisphereTrash")
                    .single()
                    .msg
                    .contains("in the future"),
            )
        }

    @Test
    fun `an item from before the app existed stays, since a reset clock wrote its date`() =
        runBlocking<Unit> {
            kit.trashed("resetclock01", "a.txt", deletedAt = LocalDateTime.of(1970, 1, 1, 0, 5))

            assertTrue(retention().onMount(kit.root.volume))

            kit.assertInTrash("resetclock01")
        }

    @Test
    fun `a daily task that is still being tried is not started a second time`() =
        runBlocking<Unit> {
            val elapsed = AtomicLong()
            val runs = AtomicInteger()
            val stuck =
                object : MountTask {
                    override val isDaily = true

                    override suspend fun onMount(volume: VolumeId): Boolean {
                        runs.incrementAndGet()
                        awaitCancellation()
                    }
                }
            val scan = MountScan({ kit.volumes }, { setOf(stuck) }, Dispatchers.IO)
            scan.clock = elapsed::get
            scan.dayCheckMs = 10
            scan.start()
            kit.jobs.waitFor { runs.get() == 1 }

            elapsed.set(86_400_000)
            delay(200)

            assertEquals(1, runs.get())
        }

    @Test
    fun `an info file that cannot be read stops the run, to be tried again`() =
        runBlocking<Unit> {
            kit.trashed("oldenough001", "a.txt", deletedAt = now.minusDays(90))
            kit.trashed("oldenough002", "b.txt", deletedAt = now.minusDays(90))
            kit.memory.failNext(FsCall.OpenRead, FsError.Io("injected"))

            assertFalse(retention().onMount(kit.root.volume))

            kit.assertInTrash("oldenough001", "oldenough002")
        }

    @Test
    fun `an old item that cannot be deleted keeps its info file, and the others still go`() =
        runBlocking<Unit> {
            kit.trashed("oldenough001", "a.txt", deletedAt = now.minusDays(90))
            kit.trashed("oldenough002", "b.txt", deletedAt = now.minusDays(90))
            kit.memory.failNext(FsCall.Delete, FsError.AccessDenied)

            assertTrue(retention().onMount(kit.root.volume))

            kit.assertInTrash("oldenough001")
        }

    @Test
    fun `the mount scan runs a daily task again once a day has passed, and the others only on mount`() =
        runBlocking<Unit> {
            val elapsed = AtomicLong()
            val daily = AtomicInteger()
            val once = AtomicInteger()
            val dailyTask =
                object : MountTask {
                    override val isDaily = true

                    override suspend fun onMount(volume: VolumeId) = true.also { daily.incrementAndGet() }
                }
            val scan =
                MountScan(
                    { kit.volumes },
                    { setOf(dailyTask, MountTask { once.incrementAndGet() > 0 }) },
                    Dispatchers.IO,
                )
            scan.clock = elapsed::get
            scan.dayCheckMs = 10
            scan.start()
            kit.jobs.waitFor { daily.get() == 1 && once.get() == 1 }

            elapsed.set(86_399_999)
            delay(100)
            assertEquals(1, daily.get())
            elapsed.set(86_400_000)
            kit.jobs.waitFor { daily.get() == 2 }
            delay(100)

            assertEquals(2, daily.get())
            assertEquals(1, once.get())
        }
}
