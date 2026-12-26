package io.github.ctorres345.hemisphere.core.archive

import org.apache.commons.compress.utils.TimeUtils
import java.nio.ByteBuffer
import java.time.Instant

/** The blocks of a rar 5, as RARLAB's technote (rarlab.com/technote.htm) describes them. */
internal class Rar5Blocks(
    private val bytesAt: (Long, Int) -> ByteArray,
) : RarBlocks {
    override val hasEnd = true

    override fun read(at: Long): RarBlock {
        val start = headerOf(bytesAt(at, CRC_BYTES + SIZE_BYTES))
        val crc = start.int32()
        val size = start.number()
        val sizeBytes = start.position() - CRC_BYTES
        if (size !in 1..MAX_HEADER) damaged("A header of $size bytes")
        // The checksum is of the size too.
        val bytes = bytesAt(at + CRC_BYTES, sizeBytes + size.toInt())
        if (crcOf(bytes) != crc) damaged("A header's checksum is wrong")
        val header = headerOf(bytes).apply { position(sizeBytes) }
        val type = header.number()
        val flags = header.number().toInt()
        val extraSize = if (flags has HAS_EXTRA) header.number() else 0
        val dataSize = if (flags has HAS_DATA) header.number() else 0
        val end = at + CRC_BYTES + bytes.size
        // A size too large to add up is one that does not fit in the file either.
        val next = if (dataSize < 0) Long.MAX_VALUE else end plusUpToMax dataSize
        return when (type) {
            MAIN -> start(header, next)
            FILE -> file(header, flags, extraSize, end until next)
            LOCK -> passwordNeeded()
            END -> RarBlock.End(header.number().toInt() has END_HAS_NEXT, number = null, next = next)
            else -> RarBlock.Other(next)
        }
    }

    private fun start(
        header: ByteBuffer,
        next: Long,
    ): RarBlock {
        val hasNumber = header.number().toInt() has MAIN_HAS_NUMBER
        val number = if (hasNumber) header.number() else 0
        return RarBlock.Start(isFirst = number == 0L, number = number, next = next)
    }

    private fun file(
        header: ByteBuffer,
        blockFlags: Int,
        extraSize: Long,
        packed: LongRange,
    ): RarBlock {
        val flags = header.number().toInt()
        val size = header.number()
        val attributes = header.number().toInt()
        val seconds = if (flags has FILE_HAS_TIME) header.int32() else null
        val crc = if (flags has FILE_HAS_CRC) header.int32() else null
        val packing = header.number().toInt()
        val isUnix = header.number() == UNIX
        val path = header.bytes(header.number().toInt()).decodeToString()
        if (size < 0 || extraSize !in 0..header.remaining()) damaged("A size is wrong")
        header.position(header.limit() - extraSize.toInt())
        val extra = extraOf(header)
        val isFolder = flags has FILE_IS_FOLDER
        return RarBlock.File(
            entry =
                ArchiveEntry(
                    path = path,
                    kind = if (extra.isLink) ArchiveEntry.Kind.Special else kindOf(attributes, isUnix, isFolder),
                    size = if (isFolder) 0 else size,
                    packedSize = packed.length,
                    modified = extra.modified ?: seconds?.let(Instant::ofEpochSecond),
                    crc = crc,
                    isLocked = extra.isLocked,
                ),
            packing = Rar5Packing(packing, extra.blake2, isSizeKnown = !(flags has FILE_SIZE_UNKNOWN)),
            packed = packed,
            startsBefore = blockFlags has STARTS_BEFORE,
            goesOn = blockFlags has GOES_ON,
        )
    }

    private class Extra(
        val isLocked: Boolean,
        val isLink: Boolean,
        val modified: Instant?,
        val blake2: ByteArray?,
    )

    /** What the records at the end of a file's [header] say. */
    private fun extraOf(header: ByteBuffer): Extra {
        var isLocked = false
        var isLink = false
        var modified: Instant? = null
        var blake2: ByteArray? = null
        while (header.hasRemaining()) {
            val size = header.number()
            if (size !in 1..header.remaining()) damaged("A record of $size bytes")
            val end = header.position() + size.toInt()
            when (header.number()) {
                EXTRA_LOCK -> isLocked = true
                EXTRA_LINK -> isLink = true
                EXTRA_TIME -> modified = modifiedIn(header)
                EXTRA_SUM -> blake2 = blake2In(header, end)
            }
            header.position(end)
        }
        return Extra(isLocked, isLink, modified, blake2)
    }

    private fun blake2In(
        record: ByteBuffer,
        end: Int,
    ): ByteArray? {
        val isBlake2 = record.number() == 0L && record.position() + BLAKE2_BYTES <= end
        return if (isBlake2) record.bytes(BLAKE2_BYTES) else null
    }

    private fun modifiedIn(record: ByteBuffer): Instant? {
        val flags = record.number().toInt()
        return when {
            !(flags has TIME_MODIFIED) -> null
            flags has TIME_IS_UNIX -> unixTimeIn(record, flags)
            else -> TimeUtils.ntfsTimeToFileTime(record.long).toInstant()
        }
    }

    private fun unixTimeIn(
        record: ByteBuffer,
        flags: Int,
    ): Instant {
        val seconds = record.int32()
        val others = listOf(TIME_CREATED, TIME_READ).count { flags has it }
        repeat(others) { record.int32() }
        // The two highest bits have another use.
        val nanos = if (flags has TIME_HAS_NANOS) record.int32() and NANOS else 0
        return Instant.ofEpochSecond(seconds, nanos)
    }

    /** A number in 7 bits per byte, the lowest ones first; the highest bit says that there are more. */
    private fun ByteBuffer.number(): Long {
        var number = 0L
        for (shift in 0 until Long.SIZE_BITS step NUMBER_BITS) {
            val next = byte()
            number = number or ((next and NUMBER_MASK).toLong() shl shift)
            if (!(next has NUMBER_GOES_ON)) return number
        }
        damaged("A number without an end")
    }

    private companion object {
        const val CRC_BYTES = 4

        /** RAR writes the size of a header in 3 bytes at most, which are 2 MiB. */
        const val SIZE_BYTES = 3
        const val MAX_HEADER = 2L * 1024 * 1024

        const val NUMBER_BITS = 7
        const val NUMBER_MASK = 0x7F
        const val NUMBER_GOES_ON = 0x80

        const val MAIN = 1L
        const val FILE = 2L
        const val LOCK = 4L
        const val END = 5L

        const val HAS_EXTRA = 0x01
        const val HAS_DATA = 0x02
        const val STARTS_BEFORE = 0x08
        const val GOES_ON = 0x10

        const val MAIN_HAS_NUMBER = 0x02
        const val END_HAS_NEXT = 0x01

        const val FILE_IS_FOLDER = 0x01
        const val FILE_HAS_TIME = 0x02
        const val FILE_HAS_CRC = 0x04
        const val FILE_SIZE_UNKNOWN = 0x08
        const val UNIX = 1L

        const val BLAKE2_BYTES = 32
        const val EXTRA_LOCK = 1L
        const val EXTRA_SUM = 2L
        const val EXTRA_TIME = 3L
        const val EXTRA_LINK = 5L

        const val TIME_IS_UNIX = 0x01
        const val TIME_MODIFIED = 0x02
        const val TIME_CREATED = 0x04
        const val TIME_READ = 0x08
        const val TIME_HAS_NANOS = 0x10
        const val NANOS = 0x3FFF_FFFFL
    }
}
