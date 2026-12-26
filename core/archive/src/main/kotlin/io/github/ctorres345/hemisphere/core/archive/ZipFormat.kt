package io.github.ctorres345.hemisphere.core.archive

import io.github.ctorres345.hemisphere.core.fs.FsErrorException
import io.github.ctorres345.hemisphere.core.fs.SeekableSource
import io.github.ctorres345.hemisphere.core.model.FsError
import org.apache.commons.compress.archivers.zip.UnicodePathExtraField
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry
import org.apache.commons.compress.archivers.zip.ZipFile
import org.apache.commons.compress.archivers.zip.ZipMethod
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.time.Instant
import java.util.zip.CRC32

/** Zip, through Apache Commons Compress. It reads the list at the archive's end, which is the one that counts. */
internal object ZipFormat : ArchiveFormat {
    override fun open(source: SeekableSource): ArchiveReader {
        val limited = ListBudget(BufferedSource(source), maxListBytes(Runtime.getRuntime().maxMemory()))
        val zip =
            ZipFile
                .builder()
                .setSeekableByteChannel(limited)
                // The list says all we need; the headers in front of each file would be read one by one.
                .setIgnoreLocalFileHeader(true)
                .get()
        limited.isListRead = true
        return ZipReader(zip)
    }

    /**
     * How long a zip's list may be for an app that has [heap] bytes of memory. At worst (tiny names, or many empty
     * extra fields) a byte of the list takes about 20 in memory, and a third of the heap may go to it: about 40,000
     * files for 256 MB.
     */
    fun maxListBytes(heap: Long): Long = minOf(heap / HEAP_SHARE / HEAP_PER_LIST_BYTE, MAX_LIST_BYTES)

    private const val MAX_LIST_BYTES = 12L * 1024 * 1024
    private const val HEAP_SHARE = 3
    private const val HEAP_PER_LIST_BYTE = 20
}

private class ZipReader(
    private val zip: ZipFile,
) : ArchiveReader {
    private val byEntry: Map<ArchiveEntry, ZipArchiveEntry> =
        zip.entries.asSequence().associateByTo(LinkedHashMap(), ::entryOf)

    override val entries = byEntry.keys.toList()

    override fun read(entry: ArchiveEntry): InputStream {
        val zipped = byEntry.getValue(entry)
        if (ZipMethod.getMethodByCode(zipped.method) !in METHODS) throw FsErrorException(FsError.Unsupported)
        return zip.getInputStream(zipped) ?: throw FsErrorException(FsError.Damaged)
    }

    override fun close() = zip.close()

    private companion object {
        val METHODS = setOf(ZipMethod.STORED, ZipMethod.DEFLATED, ZipMethod.ENHANCED_DEFLATED, ZipMethod.BZIP2)
    }
}

private fun entryOf(zipped: ZipArchiveEntry): ArchiveEntry {
    if (zipped.size < 0 || zipped.compressedSize < 0) throw FsErrorException(FsError.Damaged)
    val type = zipped.unixMode and UNIX_TYPE
    return ArchiveEntry(
        path = nameOf(zipped),
        kind =
            when {
                type != 0 && type != UNIX_FOLDER && type != UNIX_FILE -> ArchiveEntry.Kind.Special
                type == UNIX_FOLDER || zipped.isDirectory -> ArchiveEntry.Kind.Folder
                else -> ArchiveEntry.Kind.File
            },
        size = zipped.size,
        packedSize = zipped.compressedSize,
        modified = zipped.time.takeIf { it != NO_TIME }?.let(Instant::ofEpochMilli),
        crc = zipped.crc.takeIf { it >= 0 },
        isLocked = zipped.generalPurposeBit.usesEncryption(),
    )
}

private fun nameOf(zipped: ZipArchiveEntry): String {
    val raw = zipped.rawName
    val isMarked = raw == null || zipped.generalPurposeBit.usesUTF8ForNames()
    return if (isMarked) zipped.name else unicodeNameOf(zipped, raw) ?: guessedNameOf(zipped, raw)
}

/**
 * The name, for a zip that does not say how it wrote it: UTF-8 when its bytes are that, else the old DOS letters,
 * which is what the zip format says.
 */
private fun guessedNameOf(
    zipped: ZipArchiveEntry,
    raw: ByteArray,
): String {
    val name =
        try {
            raw.decodeToString(throwOnInvalidSequence = true)
        } catch (
            @Suppress("SwallowedException") e: CharacterCodingException, // it is not UTF-8
        ) {
            String(raw, DOS_LETTERS)
        }
    // Some Windows tools write `\` between names, as Commons Compress knows too.
    val hasDosSeparators = zipped.platform == ZipArchiveEntry.PLATFORM_FAT && '/' !in name
    return if (hasDosSeparators) name.replace('\\', '/') else name
}

/** The UTF-8 name some tools add beside the old one. It counts only when it was written for that same name. */
private fun unicodeNameOf(
    zipped: ZipArchiveEntry,
    raw: ByteArray,
): String? {
    val field = zipped.getExtraField(UnicodePathExtraField.UPATH_ID) as? UnicodePathExtraField ?: return null
    val sum = CRC32().apply { update(raw) }.value
    return field.takeIf { it.nameCRC32 == sum }?.unicodeName?.toString(Charsets.UTF_8)
}

private val DOS_LETTERS: Charset =
    if (Charset.isSupported("IBM437")) Charset.forName("IBM437") else Charsets.ISO_8859_1

private const val NO_TIME = -1L

/** The `S_IFMT` bits of a Unix mode; none are set in a zip made on Windows. */
private const val UNIX_TYPE = 0xF000
private const val UNIX_FOLDER = 0x4000
private const val UNIX_FILE = 0x8000

/**
 * Refuses an archive once reading its list took more than [budget] bytes. Commons Compress keeps the whole list in
 * memory and has no limit of its own, so a zip made to have millions of entries would crash the app.
 */
private class ListBudget(
    private val source: SeekableSource,
    private var budget: Long,
) : SeekableSource by source {
    var isListRead = false

    override fun read(into: ByteBuffer): Int {
        val read = source.read(into)
        if (!isListRead) {
            budget -= read
            if (budget < 0) throw FsErrorException(FsError.Unsafe)
        }
        return read
    }
}
