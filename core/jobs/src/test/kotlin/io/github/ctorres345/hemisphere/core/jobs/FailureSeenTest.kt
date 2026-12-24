package io.github.ctorres345.hemisphere.core.jobs

import android.database.sqlite.SQLiteFullException
import io.github.ctorres345.hemisphere.core.jobs.db.FailuresDao
import io.github.ctorres345.hemisphere.core.model.JobStatus
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What the user was shown of a failed job outlives the app (HEM-94). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FailureSeenTest {
    private val kit = JobsTestKit()

    @After
    fun tearDown() = kit.close()

    @Test
    fun aSeenFailureStaysSeenAfterARestartAndOthersStayNew() =
        runBlocking<Unit> {
            val seen = kit.saved(delete(path("sd", "a")), JobStatus.Failed)
            val new = kit.saved(delete(path("sd", "b")), JobStatus.Failed)
            val paused = kit.saved(delete(path("sd", "c")), JobStatus.Paused)
            val queue = kit.queue()
            queue.awaitStatus(seen, JobStatus.Failed)

            queue.markFailuresSeen(setOf(seen, paused))

            val expected = mapOf(seen to true, new to false, paused to false)
            assertEquals(expected, queue.observe().value.associate { it.id to it.failureSeen })
            val restarted = kit.queue()
            restarted.awaitStatus(seen, JobStatus.Failed)
            assertEquals(expected, restarted.observe().value.associate { it.id to it.failureSeen })
        }

    @Test
    fun aMarkThatCannotBeWrittenIsShownAndWrittenOnTheNextChange() =
        runBlocking<Unit> {
            val dao = FullDiskFailures(kit.database.failures())
            val log = FailureLog(dao)
            val id = kit.saved(delete(path("sd", "a")), JobStatus.Failed)

            log.seen(setOf(id))
            assertFalse(kit.row(id).failureSeen)

            dao.full = false
            log.save()
            assertTrue(kit.row(id).failureSeen)
        }

    private class FullDiskFailures(
        private val real: FailuresDao,
    ) : FailuresDao by real {
        var full = true

        override suspend fun setSeen(jobId: Long) {
            if (full) throw SQLiteFullException("database or disk is full")
            real.setSeen(jobId)
        }
    }
}
