package io.github.ctorres345.hemisphere.core.archive

import io.github.ctorres345.hemisphere.core.fs.FsErrorException
import io.github.ctorres345.hemisphere.core.fs.SeekableSource
import io.github.ctorres345.hemisphere.core.model.FsError
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.CRC32

/**
 * Fails with `Unsupported` when making a key for the 7z in [source] would take too long. The archive says how many
 * rounds that is, as a power of two. Commons Compress does any number of them, and nothing could stop it.
 *
 * Mostly the list is packed, and [open] unpacks it. A list that is locked itself was checked by [sevenZipListSize].
 */
internal fun checkSevenZipKeys(
    source: SeekableSource,
    open: (SeekableSource) -> SevenZFile,
) {
    var list = source.sevenZipList()?.read(source)
    if (list?.get(0) == PACKED_LIST) list = unpacked(list, source, open)
    if (list != null) checkFolders(list)
}

private fun checkFolders(list: ByteBuffer) {
    list.expect(LIST)
    when (list.get()) {
        STREAMS -> list.passFolders()

        // It has no bytes of files.
        FILES, END -> Unit

        // No program puts anything in front of them.
        else -> throw FsErrorException(FsError.Damaged)
    }
}

/** Fails with `Unsupported` for a lock with these [settings] that takes more rounds than 7-Zip itself does. */
internal fun checkRounds(settings: ByteArray) {
    val rounds = (settings.firstOrNull() ?: 0).toInt() and ROUNDS
    if (rounds > MAX_ROUNDS) throw FsErrorException(FsError.Unsupported)
}

/**
 * The packed [list] of [source], unpacked. For that [open] gets the same archive with another list, which says that
 * its only file is what [list] tells how to unpack.
 */
private fun unpacked(
    list: ByteBuffer,
    source: SeekableSource,
    open: (SeekableSource) -> SevenZFile,
): ByteBuffer {
    val streams = list.array().copyOfRange(1, list.limit())
    check(streams.last() == END)
    val archive = open(RelistedSource(source, byteArrayOf(LIST, STREAMS) + streams.dropLast(1) + ONE_FILE))
    val file = checkNotNull(archive.nextEntry)
    val bytes = archive.getInputStream(file).use { it.readBytes() }
    check(bytes.size.toLong() == file.size)
    return ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
}

/** The 7z in [source] with [list] behind it as its list. */
private class RelistedSource(
    private val source: SeekableSource,
    private val list: ByteArray,
) : SeekableSource by source {
    private val end = source.size()
    private val start = source.bytesAt(0, START_SIZE).pointTo(list, end - START_SIZE)
    private var position = 0L

    override fun position(): Long = position

    override fun position(newPosition: Long): SeekableSource = apply { position = newPosition }

    override fun size(): Long = end + list.size

    override fun read(into: ByteBuffer): Int {
        val read =
            when {
                position < START_SIZE -> into.takeFrom(start, position.toInt())
                position >= end -> into.takeFrom(list, (position - end).toInt())
                else -> source.position(position).read(into)
            }
        if (read > 0) position += read
        return read
    }
}

/** This start of a 7z, with [list] at [at] behind it as its list. */
private fun ByteBuffer.pointTo(
    list: ByteArray,
    at: Long,
): ByteArray {
    putLong(LIST_AT, at)
    putLong(LIST_AT + Long.SIZE_BYTES, list.size.toLong())
    putInt(LIST_AT + 2 * Long.SIZE_BYTES, CRC32().apply { update(list) }.value.toInt())
    putInt(SUM_AT, CRC32().apply { update(array(), LIST_AT, START_SIZE - LIST_AT) }.value.toInt())
    return array()
}

/** Reads from [bytes] at [from], as a channel does: -1 behind their end. */
private fun ByteBuffer.takeFrom(
    bytes: ByteArray,
    from: Int,
): Int {
    val count = minOf(remaining(), bytes.size - from)
    if (count <= 0) return if (hasRemaining()) -1 else 0
    put(bytes, from, count)
    return count
}

private const val LIST: Byte = 0x01
private const val STREAMS: Byte = 0x04
private const val FILES: Byte = 0x05

/** The end of the streams, with a sum for each file, and one file called "a": Commons Compress leaves out others. */
private val ONE_FILE = byteArrayOf(0x08, END, END, FILES, 1, 0x11, 5, 0, 'a'.code.toByte(), 0, 0, 0, END, END)

/** The part of the first byte of a lock's settings that is the power of two. */
private const val ROUNDS = 0x3F

/** As 7-Zip: sixteen million rounds, 32 times what it writes. */
private const val MAX_ROUNDS = 24
