package io.github.ctorres345.hemisphere.core.archive

import io.github.ctorres345.hemisphere.core.fs.SeekableSource
import java.io.Closeable
import java.io.InputStream
import java.time.Instant

/**
 * One kind of archive, such as zip (ADR 0004). It trusts nothing and checks nothing about paths or sizes: [Archives]
 * does that for every format. It fails with `IOException`; an `FsErrorException` names a known reason.
 */
internal fun interface ArchiveFormat {
    /** Reads the list of what [source] holds. The caller closes [source] when this fails, else the reader does. */
    fun open(source: SeekableSource): ArchiveReader
}

/** An open archive. [entries] are as the archive has them, in its order. */
internal interface ArchiveReader : Closeable {
    val entries: List<ArchiveEntry>

    /**
     * The bytes of the file [entry]. Files are asked for by name order, not in the archive's order, and one at a
     * time. In a format that packs files together (a solid 7z or RAR) that means unpacking the same data again.
     */
    fun read(entry: ArchiveEntry): InputStream
}

/**
 * One entry of an archive's list. [path] is the text the archive has, with `/` between names. [packedSize] is how
 * much of the archive it takes, or `null` when the format cannot tell for one file. [crc] is the CRC-32 of its
 * bytes, or `null` when the archive has none. [isLocked] when a password is needed to read it.
 */
@Suppress("LongParameterList") // What the formats know of an entry; most leave some out.
internal class ArchiveEntry(
    val path: String,
    val kind: Kind,
    val size: Long = 0,
    val packedSize: Long? = null,
    val modified: Instant? = null,
    val crc: Long? = null,
    val isLocked: Boolean = false,
) {
    /** [Special] is a link or a device: never extracted, as a link can lead out of the folder. */
    enum class Kind { File, Folder, Special }
}
