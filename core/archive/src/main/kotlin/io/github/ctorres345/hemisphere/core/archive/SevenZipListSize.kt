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
    val place = source.sevenZipList()
    return when {
        place == null -> 0
        place.size > limit -> place.size
        else -> maxOf(place.size, unpackedSize(place.read(source)))
    }
}

/** Where the list of a 7z is, and its [size] there. */
internal class SevenZipListPlace(
    val at: Long,
    val size: Long,
) {
    fun read(source: SeekableSource): ByteBuffer = source.bytesAt(at, size.toInt())
}

/** Where the list of the 7z in this source is, or `null` when this is none. */
internal fun SeekableSource.sevenZipList(): SevenZipListPlace? {
    if (size() < START_SIZE) return null
    val start = bytesAt(0, START_SIZE)
    val sum = CRC32().apply { update(start.array(), LIST_AT, START_SIZE - LIST_AT) }.value.toInt()
    val at = START_SIZE + start.getLong(LIST_AT)
    val size = start.getLong(LIST_AT + Long.SIZE_BYTES)
    val isReadable = sum == start.getInt(SUM_AT) && at >= START_SIZE && size > 0 && size <= size() - at
    return if (isReadable) SevenZipListPlace(at, size) else null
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
    val outputs = list.passFolders()
    list.expect(UNPACKED_SIZES)
    var largest = 0L
    times(outputs) {
        // A size of 8 bytes can come out negative.
        val size = list.number()
        largest = maxOf(largest, if (size < 0) Long.MAX_VALUE else size)
    }
    return largest
}

/** Passes over how the folders (runs) of a list are packed, to their sizes, and gives the number of their outputs. */
internal fun ByteBuffer.passFolders(): Long {
    expect(PACK_INFO)
    number()
    val streams = number()
    var next = get()
    if (next == SIZES) {
        passNumbers(streams)
        next = get()
    }
    if (next == SUMS) {
        expect(ALL_KNOWN)
        pass(streams * Int.SIZE_BYTES)
        next = get()
    }
    if (next != END) throw FsErrorException(FsError.Damaged)
    expect(UNPACK_INFO)
    expect(FOLDERS)
    val folders = number()
    expect(IN_PLACE)
    var outputs = 0L
    times(folders) { outputs += passFolder() }
    return outputs
}

/** Passes over how one folder is packed, and gives the number of its outputs. */
private fun ByteBuffer.passFolder(): Long {
    var inputs = 0L
    var outputs = 0L
    val coders = number()
    times(coders) {
        val flags = get().toInt()
        val method = passed((flags and ID_LENGTH).toLong())
        val isSimple = flags and HAS_COUNTS == 0
        inputs += if (isSimple) 1 else number()
        outputs += if (isSimple) 1 else number()
        val settings = if (flags and HAS_SETTINGS != 0) passed(number()) else byteArrayOf()
        if (method.contentEquals(LOCK)) checkRounds(settings)
    }
    val bound = outputs - 1
    passNumbers(bound)
    passNumbers(bound)
    val packed = inputs - bound
    if (packed > 1) passNumbers(packed)
    return outputs
}

internal const val START_SIZE = 32
internal const val SUM_AT = 8
internal const val LIST_AT = 12

internal const val END: Byte = 0x00
private const val PACK_INFO: Byte = 0x06
private const val UNPACK_INFO: Byte = 0x07
private const val SIZES: Byte = 0x09
private const val SUMS: Byte = 0x0A
private const val FOLDERS: Byte = 0x0B
private const val UNPACKED_SIZES: Byte = 0x0C
internal const val PACKED_LIST: Byte = 0x17
private const val ALL_KNOWN: Byte = 1
private const val IN_PLACE: Byte = 0

/** The method that locks a run, AES with a key made from the password. */
private val LOCK = byteArrayOf(0x06, 0xF1.toByte(), 0x07, 0x01)

private const val ID_LENGTH = 0x0F
private const val HAS_COUNTS = 0x10
private const val HAS_SETTINGS = 0x20
