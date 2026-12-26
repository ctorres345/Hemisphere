package io.github.ctorres345.hemisphere.core.fs

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.IOException
import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread

/** The waits themselves are Android's `poll`, which only a device has: see the emulator check of HEM-138. */
class LentSourceTest {
    private class Bytes(
        vararg bytes: Byte,
    ) : ByteArrayInputStream(bytes) {
        var isClosed = false

        override fun close() {
            isClosed = true
        }
    }

    @Test
    fun `bytes are read once they are there`() {
        var waits = 0
        val source = LentSource(Bytes(1, 2, 3), start = 0, length = -1) { ++waits > 2 }

        assertEquals(1, source.read())
        assertEquals(3, waits)
        assertArrayEquals(byteArrayOf(2, 3), source.readBytes())
    }

    @Test(timeout = 10_000)
    fun `it ends after its length, also when the other app leaves its end open`() {
        val bytes = Bytes(8, 9, 1, 2, 3)
        val source = LentSource(bytes, start = 2, length = 3) { bytes.available() > 0 }

        assertArrayEquals(byteArrayOf(1, 2, 3), source.readBytes())
        assertEquals(-1, source.read())
    }

    @Test
    fun `it reads its own part only, and one that ends early is an error`() {
        fun of(
            start: Long,
            length: Long,
        ) = LentSource(Bytes(8, 9, -1, 2, 3), start, length) { true }

        assertArrayEquals(byteArrayOf(-1, 2), of(2, 2).readBytes())
        assertEquals(255, of(2, 2).read())
        assertEquals(-1, of(2, 0).read())
        assertThrows(IOException::class.java) { of(2, 4).readBytes() }
        assertThrows(IOException::class.java) { of(9, 1).read() }
    }

    /** More than fits in the 32 bits that Android's own stream keeps. */
    @Test
    fun `a length over 4 GB is not cut`() {
        val source = LentSource(Bytes(1, 2, 3), start = 0, length = (1L shl 32) + 1) { true }

        assertEquals(3, source.read(ByteArray(9)))
    }

    @Test(timeout = 10_000)
    fun `closing it ends a read that waits for the other app`() {
        val stream = Bytes()
        val waiting = CountDownLatch(1)
        val source =
            LentSource(stream, start = 0, length = 9) {
                waiting.countDown()
                false
            }
        val closer =
            thread {
                waiting.await()
                source.close()
            }

        assertThrows(IOException::class.java) { source.read() }
        closer.join()
        assertTrue(stream.isClosed)
    }
}
