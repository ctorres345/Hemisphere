package io.github.ctorres345.hemisphere.core.fs.testing

import io.github.ctorres345.hemisphere.core.fs.ScratchSpace
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.ClosedChannelException
import java.nio.channels.SeekableByteChannel
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Scratch space in memory with [room] bytes, or with [claimsFreeSpace] endless room until a write runs out of it.
 * [files] has every file ever made, to check that each was closed and how much was [written][File.written] to it.
 */
class MemoryScratchSpace(
    private val room: Long = Long.MAX_VALUE,
    private val claimsFreeSpace: Boolean = false,
) : ScratchSpace {
    val files: MutableList<File> = CopyOnWriteArrayList()

    override fun free(): Long = if (claimsFreeSpace) Long.MAX_VALUE else left()

    override fun create(): SeekableByteChannel = File().also { files += it }

    private fun left() = room - files.filter { it.isOpen }.sumOf { it.size() }

    /** One scratch file. */
    inner class File : SeekableByteChannel {
        private var bytes = ByteArray(0)
        private var position = 0
        private var open = true

        /** How many bytes were written, also those cut off or written over since. */
        var written = 0L
            private set

        override fun read(into: ByteBuffer): Int {
            checkOpen()
            if (position >= bytes.size) return -1
            val count = minOf(into.remaining(), bytes.size - position)
            into.put(bytes, position, count)
            position += count
            return count
        }

        override fun write(from: ByteBuffer): Int {
            checkOpen()
            val count = from.remaining()
            val end = position + count
            if (end - bytes.size > left()) throw IOException("No space left on device")
            if (end > bytes.size) bytes = bytes.copyOf(end)
            from.get(bytes, position, count)
            position = end
            written += count
            return count
        }

        override fun position(): Long = position.toLong().also { checkOpen() }

        override fun position(newPosition: Long): SeekableByteChannel =
            apply {
                checkOpen()
                position = Math.toIntExact(newPosition)
            }

        override fun size(): Long = bytes.size.toLong()

        override fun truncate(size: Long): SeekableByteChannel =
            apply {
                checkOpen()
                if (size < bytes.size) bytes = bytes.copyOf(size.toInt())
                position = minOf(position, bytes.size)
            }

        override fun isOpen(): Boolean = open

        override fun close() {
            open = false
        }

        private fun checkOpen() {
            if (!open) throw ClosedChannelException()
        }
    }
}
