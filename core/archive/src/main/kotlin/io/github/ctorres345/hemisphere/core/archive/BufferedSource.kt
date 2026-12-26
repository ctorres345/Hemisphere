package io.github.ctorres345.hemisphere.core.archive

import io.github.ctorres345.hemisphere.core.fs.SeekableSource
import java.nio.ByteBuffer

/**
 * [source] read a [WINDOW] at a time. Formats read a list in pieces of a few bytes, some look for its start one byte
 * at a time from the end backwards, and each piece would be a call to the storage.
 */
internal class BufferedSource(
    private val source: SeekableSource,
    private val windowSize: Int = WINDOW,
) : SeekableSource by source {
    private val window = ByteArray(windowSize)
    private var start = 0L
    private var held = 0
    private var position = 0L

    override fun position(): Long = position

    override fun position(newPosition: Long): SeekableSource = apply { position = newPosition }

    override fun read(into: ByteBuffer): Int {
        val isHeld = position in start until start + held
        val read =
            when {
                !into.hasRemaining() -> 0
                !isHeld && into.remaining() >= windowSize -> source.position(position).read(into)
                isHeld || fill(into.remaining()) -> copy(into)
                else -> -1
            }
        if (read > 0) position += read
        return read
    }

    private fun copy(into: ByteBuffer): Int {
        val from = (position - start).toInt()
        val count = minOf(held - from, into.remaining())
        into.put(window, from, count)
        return count
    }

    /** Reads the window that has the next [wanted] bytes: from there on, or up to there when the reader goes back. */
    private fun fill(wanted: Int): Boolean {
        val from = if (position < start) maxOf(0, position + wanted - windowSize) else position
        held = 0
        start = from
        source.position(from)
        val bytes = ByteBuffer.wrap(window)
        while (bytes.hasRemaining() && source.read(bytes) >= 0) Unit
        held = bytes.position()
        return position < start + held
    }

    companion object {
        const val WINDOW = 64 * 1024
    }
}
