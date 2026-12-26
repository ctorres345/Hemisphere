package io.github.ctorres345.hemisphere.core.archive

import io.github.ctorres345.hemisphere.core.fs.testing.MemoryChannel
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer

class JoinedSourceTest {
    private val bytes = ByteArray(10) { it.toByte() }
    private val parts = listOf(0..3, IntRange.EMPTY, 4..8, 9..9).map { MemoryChannel(bytes.sliceArray(it)) }
    private val whole = joined(parts)

    @Test
    fun `it reads as one from any place`() {
        assertEquals(10, whole.size())
        for (start in 0..10) {
            val read = ByteBuffer.allocate(10 - start)
            whole.position(start.toLong())
            while (read.hasRemaining()) assertTrue(whole.read(read) > 0)
            assertArrayEquals(bytes.copyOfRange(start, 10), read.array())
            assertEquals(-1, whole.read(ByteBuffer.allocate(1)))
        }
    }

    @Test
    fun `closing it closes every part`() {
        whole.close()

        assertFalse(whole.isOpen)
        assertTrue(parts.none { it.isOpen })
    }

    @Test
    fun `one part stays as it is`() {
        assertSame(parts[0], joined(parts.take(1)))
    }
}
