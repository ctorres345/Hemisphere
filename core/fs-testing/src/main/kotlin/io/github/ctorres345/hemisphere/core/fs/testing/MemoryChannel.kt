package io.github.ctorres345.hemisphere.core.fs.testing

import java.nio.ByteBuffer
import java.nio.channels.ClosedChannelException
import java.nio.channels.NonWritableChannelException
import java.nio.channels.SeekableByteChannel

/** [bytes] as the read-only channel `openRandomAccess` gives. */
class MemoryChannel(
    private val bytes: ByteArray,
) : SeekableByteChannel {
    private var position = 0L
    private var open = true

    override fun read(into: ByteBuffer): Int {
        checkOpen()
        if (position >= bytes.size) return -1
        val count = minOf(into.remaining(), bytes.size - position.toInt())
        into.put(bytes, position.toInt(), count)
        position += count
        return count
    }

    override fun position(): Long = position.also { checkOpen() }

    override fun position(newPosition: Long): SeekableByteChannel {
        checkOpen()
        require(newPosition >= 0) { "negative position" }
        position = newPosition
        return this
    }

    override fun size(): Long = bytes.size.toLong().also { checkOpen() }

    override fun isOpen(): Boolean = open

    override fun close() {
        open = false
    }

    override fun write(from: ByteBuffer): Int = throw NonWritableChannelException()

    override fun truncate(size: Long): SeekableByteChannel = throw NonWritableChannelException()

    private fun checkOpen() {
        if (!open) throw ClosedChannelException()
    }
}
