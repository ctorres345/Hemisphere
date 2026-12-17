package io.github.ctorres345.hemisphere.core.jobs.copy

import io.github.ctorres345.hemisphere.core.jobs.JobCursor
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyTestKit.Companion.bytes
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyTestKit.Companion.copyRequest
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyTestKit.Companion.dst
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyTestKit.Companion.src
import io.github.ctorres345.hemisphere.core.jobs.waitFor
import io.github.ctorres345.hemisphere.core.model.JobStatus
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Cancel leaves no `.hemisphere-part-*` file and no partial final file (HEM-44). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CopyCancelTest {
    private val kit = CopyTestKit()
    private val folder = dst.child("src")

    @After
    fun tearDown() = kit.close()

    @Test
    fun `cancel mid-file deletes the temp file`() =
        runBlocking<Unit> {
            val id = startAndHold()

            kit.queue.cancel(id)
            held.release()

            assertEquals(JobStatus.Cancelled, kit.awaitEnd(id))
            kit.jobs.waitFor { kit.names(folder).isEmpty() }
            assertEquals(emptyList<String>(), kit.names(folder))
        }

    @Test
    fun `cancel after a pause deletes the temp file the pause kept`() =
        runBlocking<Unit> {
            val id = startAndHold()
            kit.queue.pause(id)
            held.release()
            kit.awaitStatus(id, JobStatus.Paused)
            assertEquals(1, kit.names(folder).count { it.startsWith(".hemisphere-part-") })

            kit.queue.cancel(id)

            assertEquals(JobStatus.Cancelled, kit.awaitEnd(id))
            kit.jobs.waitFor { kit.names(folder).isEmpty() }
            assertEquals(emptyList<String>(), kit.names(folder))
        }

    @Test
    fun `a cancel while a small file is renamed leaves no temp file`() =
        runBlocking<Unit> {
            kit.memory.putFile(src.child("a.bin"), bytes(6))
            kit.memory.addFolder(dst)
            val reached = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            kit.provider.beforeRename = {
                reached.complete(Unit)
                release.await()
            }
            val id = kit.enqueue(copyRequest(src))
            withTimeout(CopyTestKit.TIMEOUT_MS) { reached.await() }

            kit.queue.cancel(id)
            release.complete(Unit)

            kit.awaitEnd(id)
            assertEquals(listOf("a.bin"), kit.names(folder))
        }

    @Test
    fun `cancel cleanup never deletes a saved path that is no longer a temp file`() =
        runBlocking<Unit> {
            val final = folder.child("a.bin")
            kit.memory.putFile(final, bytes(6))

            kit.runner.discard(copyRequest(src), JobCursor(tempPath = final))

            assertEquals(listOf("a.bin"), kit.names(folder))
        }

    private val held = ReadGate(after = 8)

    /** Starts a copy of a 40-byte file and waits until its read is held after 8 bytes. */
    private suspend fun startAndHold() =
        kit.run {
            memory.putFile(src.child("a.bin"), bytes(40))
            memory.addFolder(dst)
            provider.gate = held
            enqueue(copyRequest(src)).also { withTimeout(CopyTestKit.TIMEOUT_MS) { held.reached.await() } }
        }
}
