package io.github.ctorres345.hemisphere.core.archive

import io.github.ctorres345.hemisphere.core.fs.SeekableSource
import io.github.ctorres345.hemisphere.core.model.ArchivePassword
import java.io.Closeable
import java.io.InputStream
import java.time.Instant

/**
 * One kind of archive, such as zip (ADR 0004). It trusts nothing and checks nothing about paths or sizes: [Archives]
 * does that for every format. It fails with `IOException`; an `FsErrorException` names a known reason.
 */
internal fun interface ArchiveFormat {
    /**
     * Reads the list of what [source] holds. [name] is for a file the archive has no name for. [password] opens the
     * locked files, and a list that is locked too. The caller closes [source] when this fails, else the reader does.
     */
    fun open(
        source: SeekableSource,
        name: String,
        password: ArchivePassword?,
    ): ArchiveReader
}

/** An open archive. [entries] are as the archive has them, in its order. */
internal interface ArchiveReader : Closeable {
    val entries: List<ArchiveEntry>

    /** The locked file whose first bytes are read soonest, to find out if a password is right. */
    val quickestLocked: ArchiveEntry? get() = entries.firstOrNull { it.isLocked && it.size > 0 }

    /**
     * The bytes of the file [entry]. Files are asked for in the caller's order, not in the archive's, and one at a
     * time. [isWantedLater] tells which ones may still be asked for: a format that packs files together can keep
     * those when it comes by them ([RunReader]).
     */
    fun read(
        entry: ArchiveEntry,
        isWantedLater: (ArchiveEntry) -> Boolean,
    ): InputStream
}

/**
 * One entry of an archive's list. [path] is the text the archive has, with `/` between names. [packedSize] is how
 * much of the archive it takes, or `null` when the format cannot tell for one file. [crc] is the CRC-32 of its
 * bytes, or `null` when the archive has none. [isLocked] when a password is needed to read it. [isPacked] unless its
 * bytes are in the archive as they are, or only locked: known for locked files alone.
 *
 * An archive can claim any date. One that no file has, too far off to count in milliseconds even, is left out.
 */
@Suppress("LongParameterList") // What the formats know of an entry; most leave some out.
internal class ArchiveEntry(
    val path: String,
    val kind: Kind,
    val size: Long = 0,
    val packedSize: Long? = null,
    modified: Instant? = null,
    val crc: Long? = null,
    val isLocked: Boolean = false,
    val isPacked: Boolean = true,
) {
    val modified: Instant? = modified?.takeIf { it in POSSIBLE_DATES }

    /** [Special] is a link or a device: never extracted, as a link can lead out of the folder. */
    enum class Kind { File, Folder, Special }
}

/** The years 1 to 9999. */
private val POSSIBLE_DATES = Instant.parse("0001-01-01T00:00:00Z")..Instant.parse("9999-12-31T23:59:59Z")

/** What [unixMode], a file's Unix mode or 0 when it has none, says it is; without one, [isFolder] does. */
internal fun kindOf(
    unixMode: Int,
    isFolder: Boolean,
): ArchiveEntry.Kind {
    val type = unixMode and UNIX_TYPE
    return when {
        type != 0 && type != UNIX_FOLDER && type != UNIX_FILE -> ArchiveEntry.Kind.Special
        type == UNIX_FOLDER || isFolder -> ArchiveEntry.Kind.Folder
        else -> ArchiveEntry.Kind.File
    }
}

/** What the [attributes] of an entry, a Unix mode when it [isUnix] and else those of Windows, say it is. */
internal fun kindOf(
    attributes: Int,
    isUnix: Boolean,
    isFolder: Boolean,
): ArchiveEntry.Kind =
    if (!isUnix && attributes has WINDOWS_LINK) {
        ArchiveEntry.Kind.Special
    } else {
        kindOf(if (isUnix) attributes else 0, isFolder)
    }

/** The attribute of a link of Windows ("reparse point"). */
internal const val WINDOWS_LINK = 0x400

/** The `S_IFMT` bits of a Unix mode; none are set in an archive made on Windows. */
private const val UNIX_TYPE = 0xF000
private const val UNIX_FOLDER = 0x4000
private const val UNIX_FILE = 0x8000
