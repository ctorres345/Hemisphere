package io.github.ctorres345.hemisphere.core.archive

import io.github.ctorres345.hemisphere.core.fs.FsErrorException
import io.github.ctorres345.hemisphere.core.model.FsError
import java.io.InputStream
import java.util.zip.CRC32

/**
 * The bytes of [file], held to what the archive's list says: exactly its size, with its checksum. Bytes past that
 * size are never given out, so a file cannot grow beyond what the space check counted. [open] runs at the first
 * read, so opening fails the same way as reading: with `IOException`, an `FsErrorException` for a known reason.
 */
internal class CheckedStream(
    private val file: ArchiveEntry,
    open: () -> InputStream,
) : InputStream() {
    private val source = lazy(LazyThreadSafetyMode.NONE, open)
    private val sum = CRC32()
    private var given = 0L

    override fun read(): Int {
        val one = ByteArray(1)
        return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and BYTE_MASK
    }

    override fun read(
        bytes: ByteArray,
        offset: Int,
        length: Int,
    ): Int {
        if (length == 0) return 0
        val left = file.size - given
        val read =
            readingArchive {
                if (left > 0) source.value.read(bytes, offset, minOf(length.toLong(), left).toInt()) else end()
            }
        return when {
            read > 0 -> {
                given += read
                sum.update(bytes, offset, read)
                read
            }

            left > 0 || (file.crc != null && file.crc != sum.value) -> {
                throw FsErrorException(FsError.Damaged)
            }

            else -> {
                -1
            }
        }
    }

    /** Throws `Damaged` when the source has more bytes than the list says. */
    private fun end(): Int = if (source.value.read() < 0) -1 else throw FsErrorException(FsError.Damaged)

    override fun close() {
        if (source.isInitialized()) source.value.close()
    }
}

/** Turns a byte into what `InputStream.read()` gives for it. */
internal const val BYTE_MASK = 0xFF
