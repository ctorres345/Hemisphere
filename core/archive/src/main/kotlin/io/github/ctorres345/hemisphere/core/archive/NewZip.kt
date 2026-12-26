package io.github.ctorres345.hemisphere.core.archive

import io.github.ctorres345.hemisphere.core.fs.FsErrorException
import io.github.ctorres345.hemisphere.core.model.FsError
import org.apache.commons.compress.archivers.zip.Zip64Mode
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.attribute.FileTime

/**
 * The bytes of a new zip that holds what [nextEntry] gives until it gives `null`. It is made while it is read: an entry
 * is asked for once the one before it is packed, so a zip of any size takes little memory. What [nextEntry] or a file
 * of it throws comes out of the read as it is. [maxSize] is the most the zip may take: one more byte is
 * `FileTooLarge`.
 *
 * Names are in UTF-8 and marked so, times are in UTC, and a zip or a file over 4 GB, or more than 65,535 entries, is
 * written as zip64.
 */
fun newZip(
    maxSize: Long? = null,
    nextEntry: () -> NewEntry?,
): InputStream = NewZip(maxSize, nextEntry)

private class NewZip(
    private val maxSize: Long?,
    private val nextEntry: () -> NewEntry?,
) : InputStream() {
    private val made = Made()
    private val zip = Packer(made)
    private val chunk = ByteArray(CHUNK)
    private var file: InputStream? = null
    private var isEnded = false
    private var given = 0L

    override fun read(): Int {
        val one = ByteArray(1)
        return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and BYTE
    }

    override fun read(
        bytes: ByteArray,
        start: Int,
        length: Int,
    ): Int {
        if (length == 0) return 0
        while (made.isEmpty && !isEnded) packMore()
        return if (made.isEmpty) -1 else give(bytes, start, length)
    }

    private fun give(
        bytes: ByteArray,
        start: Int,
        length: Int,
    ): Int {
        val count = made.take(bytes, start, length)
        given += count
        if (maxSize != null && given > maxSize) throw FsErrorException(FsError.FileTooLarge)
        return count
    }

    private fun packMore() {
        val from = file
        if (from == null) {
            nextEntry()?.let(::start) ?: end()
        } else {
            val count = from.read(chunk)
            if (count >= 0) zip.write(chunk, 0, count) else endFile(from)
        }
    }

    private fun start(entry: NewEntry) {
        val bytes = entry.open?.invoke()
        file = bytes
        val name = entry.path.joinToString("/")
        val packed = Named(if (bytes == null) "$name/" else name, isFolder = bytes == null)
        entry.modified?.let { packed.setLastModifiedTime(FileTime.from(it)) }
        if (bytes == null) packed.size = 0 else entry.size?.let { packed.size = it }
        // The sizes are written behind the file, in four or eight bytes each, which is settled before it is packed. A
        // file that cannot be packed smaller takes a little more than its size.
        val isLarge = bytes != null && (entry.size ?: Long.MAX_VALUE) > SMALL
        zip.setUseZip64(if (isLarge) Zip64Mode.Always else Zip64Mode.AsNeeded)
        zip.putArchiveEntry(packed)
        if (bytes == null) zip.closeArchiveEntry()
    }

    private fun endFile(from: InputStream) {
        file = null
        from.close()
        zip.closeArchiveEntry()
    }

    private fun end() {
        zip.setUseZip64(Zip64Mode.AsNeeded)
        zip.finish()
        isEnded = true
    }

    override fun close() {
        zip.release()
        file?.close()
    }

    private companion object {
        const val CHUNK = 64 * 1024
        const val BYTE = 0xff

        /** Files over this are written as zip64, well before they need it. */
        const val SMALL = 4_000_000_000L
    }
}

/**
 * An entry marked as made on Unix, with the rights a new file or folder gets there. Marked as from DOS, which is
 * the default, Commons Compress takes each `\` in a name for a `/`.
 */
private class Named(
    name: String,
    isFolder: Boolean,
) : ZipArchiveEntry(name) {
    init {
        unixMode = if (isFolder) FOLDER_MODE else FILE_MODE
        setName(name)
    }

    private companion object {
        const val FOLDER_MODE = 0x41ed // 040755
        const val FILE_MODE = 0x81a4 // 0100644
    }
}

/** Packs into [made]. The zip is only read forward, so nothing is ever gone back to. */
private class Packer(
    made: Made,
) : ZipArchiveOutputStream(made) {
    init {
        setEncoding(Charsets.UTF_8.name())
        setUseLanguageEncodingFlag(true)
    }

    /** Gives up the memory of the packer, also when the zip is not complete. */
    fun release() = def.end()
}

/** The bytes that are made and not yet read. */
private class Made : OutputStream() {
    private var bytes = ByteArray(FIRST)
    private var start = 0
    private var end = 0

    val isEmpty: Boolean get() = start == end

    override fun write(byte: Int) = write(byteArrayOf(byte.toByte()), 0, 1)

    override fun write(
        from: ByteArray,
        offset: Int,
        length: Int,
    ) {
        if (end + length > bytes.size) bytes = bytes.copyOf(maxOf(bytes.size * 2, end + length))
        from.copyInto(bytes, end, offset, offset + length)
        end += length
    }

    fun take(
        into: ByteArray,
        offset: Int,
        length: Int,
    ): Int {
        val count = minOf(length, end - start)
        bytes.copyInto(into, offset, start, start + count)
        start += count
        if (isEmpty) {
            start = 0
            end = 0
        }
        return count
    }

    private companion object {
        const val FIRST = 128 * 1024
    }
}
