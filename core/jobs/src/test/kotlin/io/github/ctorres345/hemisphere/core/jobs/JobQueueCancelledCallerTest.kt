package io.github.ctorres345.hemisphere.core.jobs

import android.database.sqlite.SQLiteFullException
import io.github.ctorres345.hemisphere.core.model.EnqueueResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A job is queued and shown, or not queued at all, whatever happens to the caller (HEM-121). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class JobQueueCancelledCallerTest {
    private val kit = JobsTestKit()

    @After
    fun tearDown() = kit.close()

    @Test
    fun aCallerCancelledDuringTheSaveLeavesTheJobListedAndStarted() =
        runBlocking<Unit> {
            val queue = kit.queue()
            val saving = CompletableDeferred<Unit>()
            val goOn = CompletableDeferred<Unit>()
            kit.dao.onInsert = {
                saving.complete(Unit)
                goOn.await()
            }
            val caller = async { queue.enqueue(delete(path("sd", "a"))) }
            saving.await()

            caller.cancel()
            goOn.complete(Unit)
            caller.join()

            assertEquals(queue.onlyJob().id, kit.runner.awaitStart())
            kit.dao.onInsert = {}
            assertEquals(EnqueueResult.InUse, queue.enqueue(delete(path("sd", "a"))))
        }

    @Test
    fun aCallerCancelledBeforeTheSaveQueuesNothing() =
        runBlocking<Unit> {
            val queue = kit.queue()
            queue.undoable() // the queue has read its saved jobs, so the next call waits for nothing

            launch {
                cancel()
                queue.enqueue(delete(path("sd", "a")))
            }.join()

            assertEquals(emptyList<Any>(), queue.observe().value)
            assertTrue(kit.runner.noStart())
            queue.enqueue(delete(path("sd", "a"))).id()
        }

    @Test
    fun aSaveThatFailsListsNothingAndTellsTheCaller() {
        val queue = kit.queue()
        kit.dao.onInsert = { throw SQLiteFullException("database or disk is full") }

        assertThrows(SQLiteFullException::class.java) {
            runBlocking { queue.enqueue(delete(path("sd", "a"))) }
        }

        assertEquals(emptyList<Any>(), queue.observe().value)
    }
}
