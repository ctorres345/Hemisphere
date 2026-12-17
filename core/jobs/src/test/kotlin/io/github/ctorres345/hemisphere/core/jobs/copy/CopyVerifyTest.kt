package io.github.ctorres345.hemisphere.core.jobs.copy

import io.github.ctorres345.hemisphere.core.jobs.copy.CopyTestKit.Companion.bytes
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyTestKit.Companion.copyRequest
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyTestKit.Companion.dst
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyTestKit.Companion.src
import io.github.ctorres345.hemisphere.core.model.JobStatus
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A temp file that does not hold every byte of the source is never renamed into place (HEM-44). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CopyVerifyTest {
    private val kit = CopyTestKit()
    private val file = src.child("a.bin")
    private val copied = dst.child("a.bin")

    @After
    fun tearDown() = kit.close()

    @Test
    fun `a short write is not renamed and the file is copied again once`() =
        runBlocking<Unit> {
            kit.memory.putFile(file, bytes(20))
            kit.memory.addFolder(dst)
            kit.provider.dropWrites = 1

            val (id, status) = kit.copyAndWait(copyRequest(file))

            assertEquals(JobStatus.Done, status)
            assertArrayEquals(bytes(20), kit.memory.bytesOf(copied))
            assertEquals(emptyList<Any>(), kit.records(id))
            assertEquals(listOf("a.bin"), kit.names(dst))
        }

    @Test
    fun `a short write twice fails the file and leaves nothing under its name`() =
        runBlocking<Unit> {
            kit.memory.putFile(file, bytes(20))
            kit.memory.addFolder(dst)
            kit.provider.dropWrites = 2

            val (id, status) = kit.copyAndWait(copyRequest(file))

            assertEquals(JobStatus.Failed, status)
            assertNull(kit.memory.bytesOf(copied))
            assertEquals(emptyList<String>(), kit.names(dst))
            assertEquals("Failure", kit.records(id).single().type)
        }
}
