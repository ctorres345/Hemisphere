package io.github.ctorres345.hemisphere.core.archive

import io.github.ctorres345.hemisphere.core.fs.FsErrorException
import io.github.ctorres345.hemisphere.core.fs.SeekableSource
import io.github.ctorres345.hemisphere.core.model.FsError
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.CRC32

/**
 * How many bytes the list of the 7z in [source] has, unpacked. Most lists are packed themselves, and Commons Compress
 * unpacks one into memory whatever its size, so a small file could fill the memory. A list that is over [limit] as it
 * is, is not looked into. 0 when this is no 7z: that is for Commons Compress to say.
 */
internal fun sevenZipListSize(
    source: SeekableSource,
    limit: Long,
): Long {
    if (source.size() < START_SIZE) return 0
    val start = source.bytesAt(0, START_SIZE)
    val sum = CRC32().apply { update(start.array(), LIST_AT, START_SIZE - LIST_AT) }.value.toInt()
    val at = START_SIZE + start.getLong(LIST_AT)
    val size = start.getLong(LIST_AT + Long.SIZE_BYTES)
    val isReadable = sum == start.getInt(SUM_AT) && at >= START_SIZE && size > 0 && size <= source.size() - at
    return when {
        !isReadable -> 0
        size > limit -> size
        else -> maxOf(size, unpackedSize(source.bytesAt(at, size.toInt())))
    }
}

/** The [count] bytes at [at], numbers with their low end first; damaged when it ends before them. */
internal fun SeekableSource.bytesAt(
    at: Long,
    count: Int,
): ByteBuffer {
    val bytes = ByteBuffer.allocate(count).order(ByteOrder.LITTLE_ENDIAN)
    position(at)
    while (bytes.hasRemaining()) if (read(bytes) < 0) throw FsErrorException(FsError.Damaged)
    bytes.flip()
    return bytes
}

/** The largest size [list] says that any part of it unpacks to, or 0 when it is not packed. */
private fun unpackedSize(list: ByteBuffer): Long {
    if (list.get() != PACKED_LIST) return 0
    list.expect(PACK_INFO)
    list.number()
    val streams = list.number()
    var next = list.get()
    if (next == SIZES) {
        list.passNumbers(streams)
        next = list.get()
    }
    if (next == SUMS) {
        list.expect(ALL_KNOWN)
        list.pass(streams * Int.SIZE_BYTES)
        next = list.get()
    }
    if (next != END) throw FsErrorException(FsError.Damaged)
    list.expect(UNPACK_INFO)
    list.expect(FOLDERS)
    val folders = list.number()
    list.expect(IN_PLACE)
    var outputs = 0L
    times(folders) { outputs += list.passFolder() }
    list.expect(UNPACKED_SIZES)
    var largest = 0L
    times(outputs) {
        // A size of 8 bytes can come out negative.
        val size = list.number()
        largest = maxOf(largest, if (size < 0) Long.MAX_VALUE else size)
    }
    return largest
}

/** Passes over how one folder (a run) is packed, and gives the number of its outputs. */
private fun ByteBuffer.passFolder(): Long {
    var inputs = 0L
    var outputs = 0L
    val coders = number()
    times(coders) {
        val flags = get().toInt()
        pass((flags and ID_LENGTH).toLong())
        val isSimple = flags and HAS_COUNTS == 0
        inputs += if (isSimple) 1 else number()
        outputs += if (isSimple) 1 else number()
        if (flags and HAS_SETTINGS != 0) pass(number())
    }
    val bound = outputs - 1
    passNumbers(bound)
    passNumbers(bound)
    val packed = inputs - bound
    if (packed > 1) passNumbers(packed)
    return outputs
}

/** A number of 7z: each leading 1 in the first byte stands for one more byte behind it. */
private fun ByteBuffer.number(): Long {
    val first = get().toInt() and BYTE_MASK
    var value = 0L
    var mask = HIGHEST_BIT
    for (index in 0 until Long.SIZE_BYTES) {
        if (first and mask == 0) return value or ((first and (mask - 1)).toLong() shl Byte.SIZE_BITS * index)
        value = value or ((get().toLong() and BYTE_MASK.toLong()) shl Byte.SIZE_BITS * index)
        mask = mask shr 1
    }
    return value
}

private fun ByteBuffer.passNumbers(count: Long) {
    times(count) { number() }
}

/** [count] may be any number the list claims: [block] reads on, so the end of the list stops it. */
private inline fun times(
    count: Long,
    block: () -> Unit,
) {
    var left = count
    while (left-- > 0) block()
}

private fun ByteBuffer.pass(count: Long) {
    if (count !in 0..remaining()) throw FsErrorException(FsError.Damaged)
    position(position() + count.toInt())
}

/** Commons Compress reads some lists that are written in other ways too, but no program makes those. */
private fun ByteBuffer.expect(byte: Byte) {
    if (get() != byte) throw FsErrorException(FsError.Damaged)
}

private const val START_SIZE = 32
private const val SUM_AT = 8
private const val LIST_AT = 12

private const val END: Byte = 0x00
private const val PACK_INFO: Byte = 0x06
private const val UNPACK_INFO: Byte = 0x07
private const val SIZES: Byte = 0x09
private const val SUMS: Byte = 0x0A
private const val FOLDERS: Byte = 0x0B
private const val UNPACKED_SIZES: Byte = 0x0C
private const val PACKED_LIST: Byte = 0x17
private const val ALL_KNOWN: Byte = 1
private const val IN_PLACE: Byte = 0

private const val ID_LENGTH = 0x0F
private const val HAS_COUNTS = 0x10
private const val HAS_SETTINGS = 0x20
private const val HIGHEST_BIT = 0x80
