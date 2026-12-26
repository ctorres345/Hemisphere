package io.github.ctorres345.hemisphere.core.archive

import io.github.ctorres345.hemisphere.core.fs.SeekableSource
import org.apache.commons.compress.utils.IOUtils
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.CRC32

/**
 * The rar that libarchive gets to see: one with only the files of a run, [items], taken from [source]. Their packed
 * bytes are the real ones, and all around them is written here. So libarchive has no names, links, folders and dates
 * to read, and no volumes, where it fails when a volume ends inside the few bytes that a packed block starts with.
 * They go through [buffer], a direct one that one input at a time may use. `rar.c` calls [fill] and [skip] by name.
 */
internal class RarInput(
    private val source: SeekableSource,
    items: List<RarItem>,
    val buffer: ByteBuffer,
) {
    private val pieces = piecesOf(items).iterator()
    private var piece: Piece = Piece.Written(ByteArray(0))
    private var position = 0L

    /** Puts the next bytes at the start of [buffer] and answers how many; 0 at the end. */
    fun fill(): Int {
        buffer.clear()
        if (!goOn()) return 0
        buffer.limit(minOf(piece.size - position, buffer.capacity().toLong()).toInt())
        when (val from = piece) {
            is Piece.Written -> buffer.put(from.bytes, position.toInt(), buffer.limit())
            is Piece.Packed -> readFrom(from.at.first + position)
        }
        position += buffer.position()
        return buffer.position()
    }

    private fun readFrom(at: Long) {
        source.position(at)
        IOUtils.readFully(source, buffer)
    }

    /** Passes over [count] bytes, or as many as it can, and answers how many. */
    fun skip(count: Long): Long {
        var left = count
        while (left > 0 && goOn()) {
            val step = minOf(left, piece.size - position)
            position += step
            left -= step
        }
        return count - left
    }

    /** Whether there is more, in which case [piece] has some of it at [position]. */
    private fun goOn(): Boolean {
        while (position == piece.size) {
            if (!pieces.hasNext()) return false
            piece = pieces.next()
            position = 0
        }
        return true
    }

    private sealed interface Piece {
        val size: Long

        class Written(
            val bytes: ByteArray,
        ) : Piece {
            override val size get() = bytes.size.toLong()
        }

        class Packed(
            val at: LongRange,
        ) : Piece {
            override val size get() = at.length
        }
    }

    private companion object {
        fun piecesOf(items: List<RarItem>): Sequence<Piece> =
            sequence {
                val packing = items.first().packing
                yield(Piece.Written(packing.archiveStart))
                for (item in items) {
                    val packedSize = item.packed.sumOf { it.length }
                    yield(Piece.Written(item.packing.headerOf(packedSize, item.entry.size)))
                    yieldAll(item.packed.map(Piece::Packed))
                }
                yield(Piece.Written(packing.archiveEnd))
            }
    }
}

/** How a file of a rar is packed, and how to write that down for libarchive. */
internal sealed interface RarPacking {
    /** Whether the files before it are needed to unpack it. */
    val isSolid: Boolean

    /** Whether libarchive cannot unpack it. */
    val isUnsupported: Boolean

    /** The BLAKE2sp checksum of its bytes, for the few that have that in place of a CRC-32. */
    val blake2: ByteArray?
    val archiveStart: ByteArray
    val archiveEnd: ByteArray

    fun headerOf(
        packedSize: Long,
        size: Long,
    ): ByteArray
}

/** Each number is the one of the same name in the file's own header. */
internal class Rar4Packing(
    private val version: Int,
    private val method: Int,
    private val crc: Long,
    override val isSolid: Boolean,
) : RarPacking {
    override val blake2 = null
    override val isUnsupported get() = isSolid || (method != STORED && version < FIRST_VERSION)
    override val archiveStart get() = RAR_4_SIGNATURE + block(MAIN, flags = 0, rest = ByteArray(6))
    override val archiveEnd get() = block(END, flags = MAY_BE_SKIPPED, rest = ByteArray(0))

    override fun headerOf(
        packedSize: Long,
        size: Long,
    ): ByteArray {
        val rest =
            littleEndian(REST_BYTES) {
                putInt(packedSize.toInt())
                putInt(size.toInt())
                put(UNIX)
                putInt(crc.toInt()) // libarchive compares it, always
                putInt(0) // the time
                put(version.toByte())
                put(method.toByte())
                putShort(1) // how long the name is
                putInt(PLAIN_FILE)
                putInt((packedSize ushr Int.SIZE_BITS).toInt())
                putInt((size ushr Int.SIZE_BITS).toInt())
                put(NAME)
            }
        return block(FILE, flags = HAS_BYTES or HAS_LARGE_SIZES, rest = rest)
    }

    private fun block(
        type: Int,
        flags: Int,
        rest: ByteArray,
    ): ByteArray {
        val checked =
            littleEndian(START_BYTES + rest.size) {
                put(type.toByte())
                putShort(flags.toShort())
                putShort((2 + START_BYTES + rest.size).toShort())
                put(rest)
            }
        return littleEndian(2) { putShort(crcOf(checked).toShort()) } + checked
    }

    private companion object {
        /** Not packed. */
        const val STORED = 0x30

        /** libarchive unpacks what RAR 2.9 and later packed. */
        const val FIRST_VERSION = 29

        /** Type, flags and size. */
        const val START_BYTES = 5
        const val MAIN = 0x73
        const val FILE = 0x74
        const val END = 0x7B
        const val MAY_BE_SKIPPED = 0x4000
        const val REST_BYTES = 34
        const val UNIX: Byte = 3
        const val HAS_BYTES = 0x8000
        const val HAS_LARGE_SIZES = 0x0100
    }
}

/** [packing] is the number in the file's header that says how it is packed. */
internal class Rar5Packing(
    private val packing: Int,
    override val blake2: ByteArray?,
    private val isSizeKnown: Boolean,
) : RarPacking {
    override val isSolid get() = packing has IS_SOLID
    override val isUnsupported
        get() = !isSizeKnown || packing has VERSION || (packing ushr DICTIONARY_AT and DICTIONARY) > MAX_DICTIONARY

    /** Called solid, as in a run each file needs the ones before it. */
    override val archiveStart get() = RAR_5_SIGNATURE + block(numbersOf(MAIN, 0, IS_SOLID_ARCHIVE))
    override val archiveEnd get() = block(numbersOf(END, 0, 0))

    override fun headerOf(
        packedSize: Long,
        size: Long,
    ): ByteArray =
        block(
            numbersOf(FILE, HAS_DATA, packedSize) +
                numbersOf(0, size, PLAIN_FILE.toLong(), (packing and KNOWN).toLong(), UNIX, 1) + NAME,
        )

    private fun block(header: ByteArray): ByteArray {
        val checked = numbersOf(header.size.toLong()) + header
        return littleEndian(Int.SIZE_BYTES) { putInt(crcOf(checked).toInt()) } + checked
    }

    /** Each in 7 bits per byte, the lowest ones first; the highest bit says that there are more. */
    @Suppress("MagicNumber") // They are bits.
    private fun numbersOf(vararg numbers: Long): ByteArray {
        val out = ByteArrayOutputStream()
        for (number in numbers) {
            var left = number
            while (left > 0x7F) {
                out.write((left and 0x7F or 0x80).toInt())
                left = left ushr 7
            }
            out.write(left.toInt())
        }
        return out.toByteArray()
    }

    private companion object {
        /** The bits of [packing] that have a meaning. */
        const val KNOWN = 0x7FFF
        const val VERSION = 0x3F
        const val IS_SOLID = 0x40
        const val DICTIONARY_AT = 10
        const val DICTIONARY = 0x1F

        /** 128 KiB doubled this often are 64 MiB, the largest dictionary libarchive takes. */
        const val MAX_DICTIONARY = 9

        const val MAIN = 1L
        const val FILE = 2L
        const val END = 5L
        const val IS_SOLID_ARCHIVE = 0x04L
        const val HAS_DATA = 0x02L
        const val UNIX = 1L
    }
}

internal val RAR_4_SIGNATURE = byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x00)
internal val RAR_5_SIGNATURE = byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x01, 0x00)

/** Every file has the same one, as its real one is of no use to libarchive. */
private const val NAME = 'f'.code.toByte()

/** The Unix mode of a file that everyone may read. */
private const val PLAIN_FILE = 0x81A4

internal fun crcOf(bytes: ByteArray): Long = CRC32().apply { update(bytes) }.value

private fun littleEndian(
    size: Int,
    write: ByteBuffer.() -> Unit,
): ByteArray = ByteArray(size).also { ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN).write() }
