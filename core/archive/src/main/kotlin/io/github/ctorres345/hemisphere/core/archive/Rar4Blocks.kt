package io.github.ctorres345.hemisphere.core.archive

import java.nio.ByteBuffer
import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.zip.CRC32

/** The blocks of a rar from before rar 5: RAR 1.5 to 4, which share one format. */
internal class Rar4Blocks(
    private val bytesAt: (Long, Int) -> ByteArray,
) : RarBlocks {
    /** RAR 2 wrote none. A volume without one cannot be told from a whole rar, so its other parts would be missed. */
    override var hasEnd = false
        private set

    override fun read(at: Long): RarBlock {
        val start = headerOf(bytesAt(at, START_BYTES))
        val crc = start.short16()
        val type = start.byte()
        val flags = start.short16()
        val size = start.short16()
        if (size < START_BYTES) damaged("A header of $size bytes")
        val bytes = bytesAt(at, size)
        val header = headerOf(bytes).apply { position(START_BYTES) }
        val sum = CRC32().apply { update(bytes, CRC_BYTES, size - CRC_BYTES) }.value.toInt() and SHORT_MASK
        // Some of the others have theirs of other bytes, and nothing of them is used.
        if (type in CHECKED && sum != crc) damaged("A header's checksum is wrong")
        val end = at + size
        return when (type) {
            MAIN -> start(flags, end)
            FILE -> file(header, flags, end)
            END -> end(header, flags, end)
            else -> RarBlock.Other(end + if (flags has HAS_DATA) header.int32() else 0)
        }
    }

    private fun start(
        flags: Int,
        next: Long,
    ): RarBlock {
        if (flags has MAIN_IS_LOCKED) passwordNeeded()
        hasEnd = flags has MAIN_IS_VOLUME
        // A volume only says whether it is the first one. Its end has the number.
        val isLater = flags has MAIN_IS_VOLUME && !(flags has MAIN_IS_FIRST)
        return RarBlock.Start(isFirst = !isLater, number = null, next = next)
    }

    private fun end(
        header: ByteBuffer,
        flags: Int,
        next: Long,
    ): RarBlock {
        if (flags has END_HAS_CRC) header.int32()
        val number = if (flags has END_HAS_NUMBER) header.short16().toLong() else null
        return RarBlock.End(flags has END_HAS_NEXT, number, next)
    }

    private fun file(
        header: ByteBuffer,
        flags: Int,
        end: Long,
    ): RarBlock {
        var packedSize = header.int32()
        var size = header.int32()
        val system = header.byte()
        val crc = header.int32()
        val time = header.int32().toInt()
        val version = header.byte()
        val method = header.byte()
        val nameSize = header.short16()
        val attributes = header.int32().toInt()
        if (flags has FILE_IS_LARGE) {
            packedSize += header.int32() shl Int.SIZE_BITS
            size += header.int32() shl Int.SIZE_BITS
        }
        if (packedSize < 0 || size < 0) damaged("A size is wrong")
        val path = rar4NameOf(header.bytes(nameSize), isUnicode = flags has FILE_IS_UNICODE).replace('\\', '/')
        if (flags has FILE_HAS_SALT) header.bytes(SALT_BYTES)
        val isFolder = flags and FILE_IS_FOLDER == FILE_IS_FOLDER
        return RarBlock.File(
            entry =
                ArchiveEntry(
                    path = path,
                    kind = kindOf(attributes, isUnix = system in UNIX_SYSTEMS, isFolder = isFolder),
                    size = if (isFolder) 0 else size,
                    packedSize = packedSize,
                    modified = modifiedOf(time, header.takeIf { flags has FILE_HAS_EXACT_TIME }),
                    crc = crc,
                    isLocked = flags has FILE_IS_LOCKED,
                ),
            packing = Rar4Packing(version, method, crc, isSolid = flags has FILE_IS_SOLID),
            packed = end until (end plusUpToMax packedSize),
            startsBefore = flags has STARTS_BEFORE,
            goesOn = flags has GOES_ON,
        )
    }

    /** [time] is in the device's time zone and to 2 seconds; [exact] has the rest. `null` for one that is no date. */
    @Suppress("MagicNumber") // The bits of a time as DOS writes it.
    private fun modifiedOf(
        time: Int,
        exact: ByteBuffer?,
    ): Instant? {
        val start =
            try {
                LocalDateTime.of(
                    FIRST_YEAR + (time ushr 25),
                    time ushr 21 and 0xF,
                    time ushr 16 and 0x1F,
                    time ushr 11 and 0x1F,
                    time ushr 5 and 0x3F,
                    (time and 0x1F) * 2,
                )
            } catch (
                @Suppress("SwallowedException") e: DateTimeException, // a file made without one has zeros
            ) {
                return null
            }
        return start
            .atZone(ZoneId.systemDefault())
            .toInstant()
            .plusNanos(exact?.let(::nanosIn) ?: 0)
    }

    /** What the time a file was changed has beyond its even second. It is the first of four times in [exact]. */
    @Suppress("MagicNumber") // The bits of a time as rar writes it.
    private fun nanosIn(exact: ByteBuffer): Long {
        val flags = exact.short16() ushr EXACT_MODIFIED_AT
        if (!(flags has EXACT_IS_THERE)) return 0
        // Up to three bytes, the highest ones of a 24-bit number.
        var ticks = 0L
        repeat(flags and EXACT_BYTES) { ticks = ticks ushr Byte.SIZE_BITS or (exact.byte().toLong() shl 16) }
        val second = if (flags has EXACT_ODD_SECOND) NANOS_PER_SECOND else 0
        return second + ticks * NANOS_PER_TICK
    }

    private companion object {
        /** Checksum, type, flags and size, which every block starts with. */
        const val START_BYTES = 7
        const val CRC_BYTES = 2

        const val MAIN = 0x73
        const val FILE = 0x74
        const val END = 0x7B
        val CHECKED = setOf(MAIN, FILE, END)

        const val HAS_DATA = 0x8000

        const val MAIN_IS_VOLUME = 0x0001
        const val MAIN_IS_LOCKED = 0x0080
        const val MAIN_IS_FIRST = 0x0100

        const val END_HAS_NEXT = 0x0001
        const val END_HAS_CRC = 0x0002
        const val END_HAS_NUMBER = 0x0008

        const val STARTS_BEFORE = 0x0001
        const val GOES_ON = 0x0002
        const val FILE_IS_LOCKED = 0x0004
        const val FILE_IS_SOLID = 0x0010
        const val FILE_IS_FOLDER = 0x00E0
        const val FILE_IS_LARGE = 0x0100
        const val FILE_IS_UNICODE = 0x0200
        const val FILE_HAS_SALT = 0x0400
        const val FILE_HAS_EXACT_TIME = 0x1000
        const val SALT_BYTES = 8

        /** Unix, macOS and BeOS: their attributes are a Unix mode. */
        val UNIX_SYSTEMS = 3..5

        const val FIRST_YEAR = 1980
        const val EXACT_MODIFIED_AT = 12
        const val EXACT_IS_THERE = 8
        const val EXACT_ODD_SECOND = 4
        const val EXACT_BYTES = 3
        const val NANOS_PER_SECOND = 1_000_000_000L
        const val NANOS_PER_TICK = 100L
    }
}

/**
 * The name in [bytes]. One with letters that DOS does not have is there twice when it [isUnicode]: for old programs,
 * and behind a 0 as Unicode in a short form. Without the 0 it is UTF-8. Ported from libarchive's `read_header`
 * (BSD-2-Clause, in the licenses list).
 */
internal fun rar4NameOf(
    bytes: ByteArray,
    isUnicode: Boolean,
): String {
    val end = bytes.indexOf(0)
    return when {
        !isUnicode -> dosOrUtf8(if (end < 0) bytes else bytes.copyOf(end))
        end < 0 -> bytes.decodeToString()
        else -> shortUnicode(old = bytes, packed = headerOf(bytes).apply { position(end + 1) })
    }
}

/**
 * [packed] starts with the upper byte that most letters share. Then two bits for each step say how it is written: a
 * letter below 256, one with the shared upper byte, both bytes, or a row taken from the [old] name.
 */
@Suppress("MagicNumber") // Two bits have four values.
private fun shortUnicode(
    old: ByteArray,
    packed: ByteBuffer,
): String {
    val name = StringBuilder()
    if (!packed.hasRemaining()) return ""
    val upper = packed.byte() shl Byte.SIZE_BITS
    var steps = 0
    var left = 0
    while (packed.hasRemaining()) {
        if (left == 0) {
            steps = packed.byte()
            left = Byte.SIZE_BITS
        }
        left -= 2
        when (steps ushr left and 3) {
            0 -> if (packed.hasRemaining()) name.append(packed.byte().toChar())
            1 -> if (packed.hasRemaining()) name.append((upper or packed.byte()).toChar())
            2 -> if (packed.remaining() >= 2) name.append(packed.short16().toChar())
            else -> if (packed.hasRemaining()) name.appendRow(old, packed, upper)
        }
    }
    return name.toString()
}

/** Appends letters of [old] from the same place on, moved by an offset when they have the [upper] byte. */
@Suppress("MagicNumber") // One bit is a flag and seven are a number.
private fun StringBuilder.appendRow(
    old: ByteArray,
    packed: ByteBuffer,
    upper: Int,
) {
    val count = packed.byte()
    val isMoved = count has 0x80
    val offset = if (isMoved) packed.byte() else 0
    repeat((count and 0x7F) + 2) {
        val letter = old.getOrNull(length) ?: return
        val low = letter + offset and BYTE_MASK
        append((if (isMoved) upper or low else low).toChar())
    }
}
