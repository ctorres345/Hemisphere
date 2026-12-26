package io.github.ctorres345.hemisphere.core.archive

import io.github.ctorres345.hemisphere.core.fs.FsErrorException
import io.github.ctorres345.hemisphere.core.model.FsError
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer

/**
 * Unpacks the files of a rar one behind the other, through libarchive (`src/main/cpp/rar.c`). It is native code, so
 * it gets as little to do as possible: what the archive holds is [RarList]'s to find out.
 */
@Suppress("TooManyFunctions") // Seven of them are the native ones.
internal class RarUnpacker(
    private val input: RarInput,
) : Closeable {
    private var handle = open(input, input.buffer)

    init {
        if (handle == 0L) throw FsErrorException(FsError.TooMuchMemory)
        try {
            checked { start(handle, input).toLong() }
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Throwable, // whatever the input throws
        ) {
            close()
            throw e
        }
    }

    /** How many files it is past. */
    var passed = 0
        private set

    /** After a failure libarchive cannot go on. */
    var isBroken = false
        private set

    /** Why libarchive could not go on. `null` when it was the input that threw, as that may work the next time. */
    var failure: IOException? = null
        private set

    /** The checksum the file [next] went to must have. */
    private var blake2: ByteArray? = null

    /**
     * Goes to the next file and answers its size. What is left of the one before is unpacked if the next needs it.
     * [blake2] is the checksum it must have, for the few that have one of that kind.
     */
    fun next(blake2: ByteArray? = null): Long {
        val size = checked { next(handle, input, sums = blake2 != null) }
        this.blake2 = blake2
        if (size == AT_END) throw IOException("The archive ends before the file")
        passed++
        return size
    }

    /**
     * The bytes of the entry [next] went to. It must have some: libarchive cannot go on in a solid rar once it was
     * asked for the bytes of an empty file.
     */
    fun content(): InputStream =
        object : InputStream() {
            override fun read(): Int {
                val one = ByteArray(1)
                return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and BYTE_MASK
            }

            override fun read(
                bytes: ByteArray,
                offset: Int,
                length: Int,
            ): Int {
                // The native side trusts these.
                val fits = offset >= 0 && length >= 0 && length <= bytes.size - offset
                if (!fits) throw IndexOutOfBoundsException("$length at $offset")
                if (length == 0) return 0
                // Each call gives a part, and whoever writes them is faster with full buffers.
                var filled = 0
                while (filled < length) {
                    val count = checked { read(handle, input, bytes, offset + filled, length - filled).toLong() }
                    if (count == AT_END) break
                    filled += count.toInt()
                }
                if (filled == 0) compareSum()
                return if (filled == 0) -1 else filled
            }
        }

    private fun compareSum() {
        val wanted = blake2 ?: return
        blake2 = null
        if (!wanted.contentEquals(sum(handle))) throw IOException("The checksum is wrong")
    }

    /** What [call] answers, unless that is a failure. When the input threw, [call] does too. */
    private inline fun checked(call: () -> Long): Long {
        // A pointer: with 0 the app would crash.
        if (handle == 0L) throw IOException("The archive is closed")
        isBroken = true
        val answer = call()
        if (answer >= AT_END) {
            isBroken = false
            return answer
        }
        val reason = reason(handle).orEmpty()
        val why =
            when {
                answer == NO_MEMORY -> FsErrorException(FsError.TooMuchMemory)
                UNSUPPORTED.any(reason::startsWith) -> FsErrorException(FsError.Unsupported)
                else -> IOException(reason)
            }
        failure = why
        throw why
    }

    override fun close() {
        if (handle != 0L) close(handle)
        handle = 0
    }

    private external fun open(
        input: RarInput,
        buffer: ByteBuffer,
    ): Long

    private external fun start(
        handle: Long,
        input: RarInput,
    ): Int

    private external fun next(
        handle: Long,
        input: RarInput,
        sums: Boolean,
    ): Long

    private external fun read(
        handle: Long,
        input: RarInput,
        bytes: ByteArray,
        offset: Int,
        length: Int,
    ): Int

    private external fun sum(handle: Long): ByteArray?

    private external fun reason(handle: Long): String?

    private external fun close(handle: Long)

    companion object {
        // The same as in rar.c.
        private const val AT_END = -1L
        private const val NO_MEMORY = -3L

        /** What libarchive says of ways to pack it does not know, and that only show while it unpacks. */
        private val UNSUPPORTED = listOf("Parsing filters is unsupported", "Unsupported filter type")

        init {
            System.loadLibrary("hemisphere-rar")
        }

        /** The most bytes a file in a RAR 5 archive can have, packed or not: under 2 GiB for a 32-bit app. */
        @JvmStatic
        external fun largestSize(): Long
    }
}
