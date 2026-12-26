package io.github.ctorres345.hemisphere.core.archive

import io.github.ctorres345.hemisphere.core.fs.SeekableSource
import io.github.ctorres345.hemisphere.core.fs.testing.MemoryChannel
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.nio.ByteBuffer
import kotlin.random.Random

class BufferedSourceTest {
    private val bytes = Random(1).nextBytes(BufferedSource.WINDOW * 3 + 17)
    private val counted = Counted(MemoryChannel(bytes))
    private val source = BufferedSource(counted)

    private fun read(
        at: Long,
        count: Int,
    ): ByteArray {
        source.position(at)
        val into = ByteBuffer.allocate(count)
        while (into.hasRemaining() && source.read(into) >= 0) Unit
        assertEquals(at + into.position(), source.position())
        return into.array().copyOf(into.position())
    }

    @Test
    fun `gives the same bytes from any place, in any size`() {
        val random = Random(2)
        repeat(2_000) {
            val at = random.nextInt(bytes.size)
            val count = random.nextInt(1, if (it % 10 == 0) BufferedSource.WINDOW * 2 else 50)
            assertArrayEquals(bytes.copyOfRange(at, minOf(at + count, bytes.size)), read(at.toLong(), count))
        }
    }

    @Test
    fun `ends where the file ends`() {
        assertEquals(0, read(bytes.size.toLong(), 5).size)
        assertEquals(0, read(bytes.size + 100L, 5).size)
        assertEquals(-1, source.read(ByteBuffer.allocate(1)))
    }

    @Test
    fun `small steps back from the end read the storage a few times only`() {
        for (at in bytes.size - 4L downTo 0) read(at, 4)

        assertTrue("${counted.reads} reads", counted.reads < 20)
    }

    @Test
    fun `a read that failed is not taken for bytes`() {
        read(0, 1)
        counted.fails = true
        assertThrows(IOException::class.java) { read(BufferedSource.WINDOW * 2L, 4) }
        counted.fails = false

        assertArrayEquals(
            bytes.copyOfRange(BufferedSource.WINDOW * 2, BufferedSource.WINDOW * 2 + 4),
            read(BufferedSource.WINDOW * 2L, 4),
        )
    }

    private class Counted(
        private val channel: SeekableSource,
    ) : SeekableSource by channel {
        var reads = 0
        var fails = false

        override fun read(into: ByteBuffer): Int {
            if (fails) throw IOException("gone")
            reads++
            return channel.read(into)
        }
    }
}
