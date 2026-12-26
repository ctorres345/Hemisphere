package io.github.ctorres345.hemisphere.core.jobs

import io.github.ctorres345.hemisphere.core.model.EnqueueResult
import io.github.ctorres345.hemisphere.core.model.JobStatus
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The text editor and the jobs never work on one file at the same time (HEM-152). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FileClaimsTest {
    private val kit = JobsTestKit()
    private val file = path("sd", "ROMs", "a.cfg")

    @After
    fun tearDown() = kit.close()

    @Test
    fun aFileThatAJobUsesIsNotGiven() =
        runBlocking<Unit> {
            val queue = kit.queue()
            queue.enqueue(delete(path("sd", "ROMs"))).id()
            assertNull(queue.claim(file) { "ran" })
            assertEquals("ran", queue.claim(path("sd", "b.cfg")) { "ran" })
        }

    @Test
    fun aJobSavedByAnEarlierRunCounts() =
        runBlocking<Unit> {
            kit.saved(delete(file), JobStatus.Paused)
            assertNull(kit.queue().claim(file) { "ran" })
        }

    @Test
    fun noJobAndNoOtherSaveGetsTheFileMeanwhile() =
        runBlocking<Unit> {
            val queue = kit.queue()
            queue.claim(file) {
                assertEquals(EnqueueResult.InUse, queue.enqueue(delete(path("sd", "ROMs"))))
                assertNull(queue.claim(file) { "ran" })
                "ran"
            }
            queue.enqueue(delete(path("sd", "ROMs"))).id()
        }

    @Test
    fun aCancelledClaimIsGivenBack() =
        runBlocking<Unit> {
            val queue = kit.queue()
            val began = CompletableDeferred<Unit>()
            val claim =
                launch {
                    queue.claim(file) {
                        began.complete(Unit)
                        CompletableDeferred<Unit>().await()
                    }
                }
            began.await()
            claim.cancelAndJoin()
            assertEquals("ran", queue.claim(file) { "ran" })
        }
}
