package io.github.ctorres345.hemisphere.core.archive

import org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry
import org.apache.commons.compress.archivers.sevenz.SevenZMethod
import org.apache.commons.compress.archivers.sevenz.SevenZOutputFile
import org.apache.commons.compress.utils.SeekableInMemoryByteChannel
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.CRC32

/** A 7z as `7z a -mx0 -p` makes it, but with an open list: its file "film" has [bytes], locked and not packed. */
internal fun lockedSevenZipOf(bytes: ByteArray): ByteArray {
    val target = SeekableInMemoryByteChannel()
    SevenZOutputFile(target, PASSWORD.toCharArray()).use { archive ->
        archive.setContentCompression(SevenZMethod.COPY)
        archive.putArchiveEntry(SevenZArchiveEntry().apply { name = "film" })
        archive.write(bytes)
        archive.closeArchiveEntry()
    }
    return target.array().copyOf(target.size().toInt())
}

/** This 7z with a list as most have it: one that tells where the real list is and how it is packed (here: as it is). */
internal fun ByteArray.withPackedList(): ByteArray {
    val start = ByteBuffer.wrap(copyOf(START_SIZE)).order(ByteOrder.LITTLE_ENDIAN)
    val place = start.getLong(LIST_AT).toInt()
    val real = START_SIZE + place until size
    // A number of 7z that takes 4 bytes behind its first.
    val number = { value: Int ->
        byteArrayOf(0xF0.toByte()) +
            ByteBuffer
                .allocate(Int.SIZE_BYTES)
                .order(ByteOrder.LITTLE_ENDIAN)
                .putInt(value)
                .array()
    }
    val list =
        byteArrayOf(PACKED_LIST, 0x06) + number(place) + byteArrayOf(1, 0x09) + number(real.count()) + END +
            byteArrayOf(0x07, 0x0B, 1, 0, 1, 1, 0, 0x0C) + number(real.count()) + END + END
    start.putLong(LIST_AT, place + real.count().toLong()).putLong(LIST_AT + 8, list.size.toLong())
    start.putInt(LIST_AT + 16, CRC32().apply { update(list) }.value.toInt())
    start.putInt(SUM_AT, CRC32().apply { update(start.array(), LIST_AT, START_SIZE - LIST_AT) }.value.toInt())
    return start.array() + drop(START_SIZE).toByteArray() + list
}
