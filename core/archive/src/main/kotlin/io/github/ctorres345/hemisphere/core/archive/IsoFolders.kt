package io.github.ctorres345.hemisphere.core.archive

import io.github.ctorres345.hemisphere.core.fs.FsErrorException
import io.github.ctorres345.hemisphere.core.model.FsError
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset

/** One entry of a folder of an ISO 9660 disc. [extra] is what stands behind it, such as its Rock Ridge fields. */
@Suppress("LongParameterList") // The fields of the format.
internal class IsoRecord(
    /** How many bytes it takes in its folder. */
    val length: Int,
    val name: ByteArray,
    /** The block its bytes start at. */
    val block: Long,
    val size: Long,
    val modified: Instant?,
    private val flags: Int,
    val extra: ByteArray,
) {
    val isFolder: Boolean get() = flags has FOLDER

    /** The rest of this file is in the next record. */
    val goesOn: Boolean get() = flags has GOES_ON

    /** What an old Mac keeps beside a file; not a file of its own. */
    val isAside: Boolean get() = flags has ASIDE

    /** The folder itself or the one above it, which every folder starts with. */
    val isDots: Boolean get() = name.size == 1 && name[0] in DOTS

    private companion object {
        const val FOLDER = 0x02
        const val ASIDE = 0x04
        const val GOES_ON = 0x80
        val DOTS = 0..1
    }
}

/** The record at [at] of [bytes], or `null` when there is none. */
internal fun isoRecordAt(
    bytes: ByteBuffer,
    at: Int,
): IsoRecord? {
    val length = if (at < bytes.limit()) bytes.byteAt(at) else 0
    if (length == 0) return null
    val nameEnd =
        NAME_AT + if (length > NAME_AT && at + length <= bytes.limit()) bytes.byteAt(at + NAME_LENGTH_AT) else BYTE_MASK
    if (nameEnd > length) throw FsErrorException(FsError.Damaged)
    // A byte is left free behind a name of even length, so that the next field starts at an even place.
    val extraAt = minOf(nameEnd + (nameEnd and 1), length)
    return IsoRecord(
        length = length,
        name = bytes.array().copyOfRange(at + NAME_AT, at + nameEnd),
        block = bytes.uintAt(at + BLOCK_AT) + bytes.byteAt(at + 1),
        size = bytes.uintAt(at + SIZE_AT),
        modified = dateAt(bytes, at + DATE_AT),
        flags = bytes.byteAt(at + FLAGS_AT),
        extra = bytes.array().copyOfRange(at + extraAt, at + length),
    )
}

/** Years since 1900, then month to second, then how far from UTC in quarters of an hour. */
private fun dateAt(
    bytes: ByteBuffer,
    at: Int,
): Instant? {
    val (year, month, day) = List(DATE_NUMBERS) { bytes.byteAt(at + it) }
    val (hour, minute, second) = List(DATE_NUMBERS) { bytes.byteAt(at + DATE_NUMBERS + it) }
    val quarters = bytes.get(at + 2 * DATE_NUMBERS).toInt()
    return try {
        LocalDateTime
            .of(FIRST_YEAR + year, month, day, hour, minute, second)
            .toInstant(
                ZoneOffset.ofTotalSeconds(quarters * QUARTER_SECONDS),
            )
    } catch (
        @Suppress("SwallowedException") e: DateTimeException, // left empty, or nonsense
    ) {
        null
    }
}

internal fun ByteBuffer.uintAt(at: Int): Long = getInt(at).toLong() and UINT

/**
 * Lists what is in the folders of [volume], from its top down. The disc has only the name of each file, so a small one
 * can have many files deep in folders with long names. So the records, and also the letters of all paths, may be
 * [maxListBytes] together, as in the list of a zip. The rest of a folder's last sector is empty and takes no memory.
 */
internal class IsoFolders(
    private val image: IsoImage,
    private val volume: IsoVolume,
    maxListBytes: Long,
) {
    private class Folder(
        val block: Long,
        val size: Long,
        val path: List<String>,
    )

    private val rockRidge =
        if (volume.hasJolietNames) {
            null
        } else {
            image.rockRidgeSkip(volume)?.let {
                RockRidge(image, volume.blockSize, it)
            }
        }
    private val files = mutableListOf<IsoFile>()
    private var recordBytes = maxListBytes
    private var pathLetters = maxListBytes
    private val ahead = ArrayDeque<Folder>()

    // A folder that says it holds one above it would be read without end.
    private val seen = mutableSetOf<Long>()

    fun read(): List<IsoFile> {
        enter(Folder(volume.root.block, volume.root.size, emptyList()))
        while (ahead.isNotEmpty()) read(ahead.removeFirst())
        return files
    }

    private fun enter(folder: Folder) {
        // One deeper than what `ArchiveTree` takes, so that it tells what was left out.
        if (folder.path.size <= ArchiveTree.MAX_DEPTH && seen.add(folder.block)) ahead += folder
    }

    private fun read(folder: Folder) {
        var ranges = mutableListOf<LongRange>()
        for (record in recordsIn(folder)) {
            recordBytes -= record.length
            if (recordBytes < 0) throw FsErrorException(FsError.Unsafe)
            // An empty file is nowhere, whatever block it names.
            rangeOf(record).takeUnless { it.isEmpty() }?.let(ranges::add)
            // The parts of a large file all have its name.
            if (!record.goesOn) {
                add(record, folder.path, ranges)
                ranges = mutableListOf()
            }
        }
    }

    /** A record never goes from one sector into the next: what is left of a sector is empty. */
    private fun recordsIn(folder: Folder): Sequence<IsoRecord> =
        sequence {
            for (start in 0 until folder.size step IsoImage.SECTOR) {
                val count = minOf(IsoImage.SECTOR, folder.size - start).toInt()
                val sector = image.bytesAt(folder.block * volume.blockSize + start, count)
                var at = 0
                while (true) {
                    val record = isoRecordAt(sector, at) ?: break
                    if (!record.isDots && !record.isAside) yield(record)
                    at += record.length
                }
            }
        }

    private fun rangeOf(record: IsoRecord): LongRange =
        (record.block * volume.blockSize).let { it until it + record.size }

    private fun add(
        record: IsoRecord,
        parent: List<String>,
        ranges: List<LongRange>,
    ) {
        val fields = rockRidge?.fieldsOf(record)
        // It was too deep for the format and is also listed where it belongs.
        if (fields?.isMovedAway == true) return
        val path = parent + (fields?.name ?: plainNameOf(record))
        pathLetters -= path.sumOf { it.length + 1 }
        if (pathLetters < 0) throw FsErrorException(FsError.Unsafe)
        val isFolder = record.isFolder || fields?.movedTo != null
        val kind =
            when {
                isAudio(record) -> ArchiveEntry.Kind.Special
                fields?.isLink == true -> ArchiveEntry.Kind.Special
                else -> kindOf(fields?.mode ?: 0, isFolder)
            }
        val isFile = kind == ArchiveEntry.Kind.File
        if (isFile && ranges.any { it.last >= image.size }) throw FsErrorException(FsError.Damaged)
        val entry =
            ArchiveEntry(
                path.joinToString("/"),
                kind,
                size = if (isFile) ranges.sumOf { it.length } else 0,
                modified = record.modified,
            )
        files += IsoFile(entry, if (isFile) ranges else emptyList())
        if (kind == ArchiveEntry.Kind.Folder) enter(folderOf(record, fields?.movedTo, path))
    }

    /** Where the folder of [record] really is: at block [movedTo] when it was too deep, and its size is told there. */
    private fun folderOf(
        record: IsoRecord,
        movedTo: Long?,
        path: List<String>,
    ): Folder {
        if (movedTo == null) return Folder(record.block, record.size, path)
        val self = isoRecordAt(image.bytesAt(movedTo * volume.blockSize, IsoImage.SECTOR.toInt()), 0)
        return Folder(movedTo, self?.size ?: 0, path)
    }

    /** The name without what the format adds: `;1`, and a dot behind a name that has no ending. */
    private fun plainNameOf(record: IsoRecord): String {
        val name =
            if (volume.hasJolietNames) record.name.toString(Charsets.UTF_16BE) else dosOrUtf8(record.name)
        val withoutVersion = if (record.isFolder) name else name.replace(VERSION, "")
        return if (volume.hasJolietNames || record.isFolder) withoutVersion else withoutVersion.removeSuffix(".")
    }

    /**
     * Whether this is a song of a CD that also has files: it is listed, but its sound is on a track that an image has
     * no room for. The fields of CD-ROM XA say so.
     */
    private fun isAudio(record: IsoRecord): Boolean {
        val extra = record.extra
        val isXa =
            extra.size > XA_MARK_AT + 1 && extra[XA_MARK_AT] == 'X'.code.toByte() &&
                extra[XA_MARK_AT + 1] == 'A'.code.toByte()
        return isXa && extra[XA_KIND_AT].toInt() has XA_AUDIO
    }

    private companion object {
        val VERSION = Regex(";\\d*$")
        const val XA_KIND_AT = 4
        const val XA_MARK_AT = 6
        const val XA_AUDIO = 0x40
    }
}

/** What the Rock Ridge fields of a record say. */
internal class RockRidgeFields(
    val name: String?,
    val mode: Int?,
    val isLink: Boolean,
    /** The block of the folder this record stands for. */
    val movedTo: Long?,
    val isMovedAway: Boolean,
)

/**
 * Reads the Rock Ridge fields: Unix names and kinds, kept behind each record of an ISO 9660 folder after [skip] bytes.
 * They go on elsewhere in the [image] when they do not fit there.
 */
internal class RockRidge(
    private val image: IsoImage,
    private val blockSize: Int,
    private val skip: Int,
) {
    private class Field(
        val kind: String,
        val bytes: ByteBuffer,
    )

    fun fieldsOf(record: IsoRecord): RockRidgeFields {
        val fields = allFields(record.extra.drop(skip).toByteArray())
        val name =
            fields
                .filter { it.kind == "NM" && it.bytes.limit() > NAME_FLAGS_AT }
                // The other flags are for the folder itself and the one above.
                .filterNot { it.bytes.byteAt(NAME_FLAGS_AT) has NAME_IS_DOTS }
                .flatMap { it.bytes.array().drop(NAME_FLAGS_AT + 1) }
        return RockRidgeFields(
            name = if (name.isEmpty()) null else dosOrUtf8(name.toByteArray()),
            mode = fields.number("PX")?.toInt(),
            isLink = fields.any { it.kind == "SL" },
            movedTo = fields.number("CL"),
            isMovedAway = fields.any { it.kind == "RE" },
        )
    }

    private fun List<Field>.number(kind: String): Long? =
        firstOrNull { it.kind == kind && it.bytes.limit() >= NUMBER_AT + Int.SIZE_BYTES }?.bytes?.uintAt(NUMBER_AT)

    private fun allFields(own: ByteArray): List<Field> {
        val fields = fieldsIn(own).toMutableList()
        var more = fields.firstOrNull { it.isMore }
        repeat(MAX_MORE) {
            val at = more?.bytes ?: return fields
            val length = at.uintAt(MORE_LENGTH_AT).coerceAtMost(IsoImage.SECTOR).toInt()
            val next =
                fieldsIn(image.bytesAt(at.uintAt(NUMBER_AT) * blockSize + at.uintAt(MORE_OFFSET_AT), length).array())
            fields += next
            more = next.firstOrNull { it.isMore }
        }
        return fields
    }

    private val Field.isMore: Boolean get() = kind == "CE" && bytes.limit() >= MORE_LENGTH_AT + Int.SIZE_BYTES

    private fun fieldsIn(bytes: ByteArray): List<Field> {
        val fields = mutableListOf<Field>()
        var at = 0
        while (at + SMALLEST_FIELD <= bytes.size) {
            val length = bytes[at + 2].toInt() and BYTE_MASK
            if (length < SMALLEST_FIELD || at + length > bytes.size) break
            val field = ByteBuffer.wrap(bytes.copyOfRange(at, at + length)).order(ByteOrder.LITTLE_ENDIAN)
            fields += Field(String(bytes, at, 2, Charsets.ISO_8859_1), field)
            at += length
        }
        return fields
    }

    private companion object {
        const val SMALLEST_FIELD = 4
        const val NAME_FLAGS_AT = 4
        const val NAME_IS_DOTS = 0x06
        const val NUMBER_AT = 4
        const val MORE_OFFSET_AT = 12
        const val MORE_LENGTH_AT = 20

        /** A name of 255 letters needs two. */
        const val MAX_MORE = 8
    }
}

private const val BLOCK_AT = 2
private const val SIZE_AT = 10
private const val DATE_AT = 18
private const val FLAGS_AT = 25
private const val NAME_LENGTH_AT = 32
private const val NAME_AT = 33
private const val DATE_NUMBERS = 3
private const val FIRST_YEAR = 1900
private const val QUARTER_SECONDS = 15 * 60
private const val UINT = 0xFFFF_FFFFL
