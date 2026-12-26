package io.github.ctorres345.hemisphere.core.archive

import io.github.ctorres345.hemisphere.core.fs.SeekableSource
import java.nio.ByteBuffer
import java.nio.channels.NonWritableChannelException

/** The files of an archive in [parts], one behind the other as if they were one. Closing it closes them all. */
fun joined(parts: List<SeekableSource>): SeekableSource = parts.singleOrNull() ?: JoinedSource(parts)

private class JoinedSource(
    private val parts: List<SeekableSource>,
) : SeekableSource {
    /** Where each part ends. */
    private val ends by lazy { parts.runningFold(0L) { end, part -> end + part.size() }.drop(1) }
    private var position = 0L
    private var isOpen = true

    override fun read(into: ByteBuffer): Int {
        val index = ends.indexOfFirst { position < it }
        if (index < 0 || !into.hasRemaining()) return if (into.hasRemaining()) -1 else 0
        val start = if (index == 0) 0 else ends[index - 1]
        val read = parts[index].position(position - start).read(into)
        if (read > 0) position += read
        return read
    }

    override fun position(): Long = position

    override fun position(newPosition: Long): SeekableSource = apply { position = newPosition }

    override fun size(): Long = ends.lastOrNull() ?: 0

    override fun write(from: ByteBuffer): Int = throw NonWritableChannelException()

    override fun truncate(size: Long): SeekableSource = throw NonWritableChannelException()

    override fun isOpen(): Boolean = isOpen

    override fun close() {
        isOpen = false
        val failures = parts.mapNotNull { runCatching { it.close() }.exceptionOrNull() }
        failures.firstOrNull()?.let { throw it }
    }
}
