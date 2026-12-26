package io.github.ctorres345.hemisphere.core.fs

import android.content.res.AssetFileDescriptor
import android.os.ParcelFileDescriptor
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import java.io.IOException
import java.io.InputStream

/**
 * [length] bytes of [stream], from byte [start], out of what another app opened. A [length] below 0 is not known.
 * Android's own stream for this cuts a length of 4 GB or more.
 *
 * It may be a pipe, which the other app fills whenever it likes. Closing a descriptor does not end a read that waits on
 * it, so this one waits for bytes a moment at a time ([awaitBytes], true once a read returns at once), and [close] from
 * another thread ends it. After [length] bytes it ends without a wait, since the other app may leave its end open.
 *
 * Known limit: a read of a file that the other app serves itself, as a cloud app may, cannot be ended.
 */
internal class LentSource(
    private val stream: InputStream,
    start: Long,
    private val length: Long,
    private val awaitBytes: () -> Boolean,
) : InputStream() {
    private val lock = Any()

    @Volatile private var closed = false

    /** How far the read is, from [start]. */
    private var passed = -start

    override fun read(): Int {
        val one = ByteArray(1)
        return if (read(one, 0, 1) < 0) -1 else one[0].toUByte().toInt()
    }

    override fun read(
        bytes: ByteArray,
        start: Int,
        count: Int,
    ): Int {
        while (passed < 0) if (readUpTo(0, ByteArray(SKIP_BYTES), 0, SKIP_BYTES) < 0) throw endedEarly()
        if (length in 0..passed) return -1
        val read = readUpTo(if (length < 0) Long.MAX_VALUE else length, bytes, start, count)
        if (read < 0 && length >= 0) throw endedEarly()
        return read
    }

    private fun endedEarly() = IOException("ended before its length")

    /** Reads no byte at or after [end]. */
    private fun readUpTo(
        end: Long,
        bytes: ByteArray,
        start: Int,
        count: Int,
    ): Int {
        val most = minOf(count.toLong(), end - passed).toInt()
        return whenReady { stream.read(bytes, start, most) }.also { if (it > 0) passed += it }
    }

    /** The descriptor is only closed between two waits: its number could be another file's right after. */
    override fun close() {
        closed = true
        synchronized(lock) { stream.close() }
    }

    private fun whenReady(read: () -> Int): Int {
        while (!closed) {
            synchronized(lock) { if (!closed && awaitBytes()) return read() }
        }
        throw IOException("closed")
    }

    companion object {
        private const val WAIT_MILLIS = 200
        private const val SKIP_BYTES = 8192

        fun of(opened: AssetFileDescriptor): LentSource {
            val file = opened.parcelFileDescriptor
            val stream = ParcelFileDescriptor.AutoCloseInputStream(file)
            val length = opened.declaredLength
            if (opened.startOffset < 0) {
                stream.close()
                throw IOException("starts before its first byte")
            }
            if (file.statSize < 0) return LentSource(stream, opened.startOffset, length) { hasBytes(file) }
            if (length >= 0) stream.channel.position(opened.startOffset)
            return LentSource(stream, 0, length) { true }
        }

        private fun hasBytes(pipe: ParcelFileDescriptor): Boolean {
            val polled =
                StructPollfd().apply {
                    fd = pipe.fileDescriptor
                    events = OsConstants.POLLIN.toShort()
                }
            return try {
                // Also true when the other app closed its end, which the read then tells.
                Os.poll(arrayOf(polled), WAIT_MILLIS) > 0
            } catch (e: ErrnoException) {
                if (e.errno != OsConstants.EINTR) throw IOException(e)
                false
            }
        }
    }
}
