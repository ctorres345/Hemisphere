package io.github.ctorres345.hemisphere.core.archive

import io.github.ctorres345.hemisphere.core.fs.FsErrorException
import io.github.ctorres345.hemisphere.core.fs.SeekableSource
import io.github.ctorres345.hemisphere.core.model.FsError
import org.apache.commons.compress.utils.IOUtils
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * An entry of a rar. Its packed bytes are at [packed], a range for each volume it is in.
 */
internal class RarItem(
    val entry: ArchiveEntry,
    val packing: RarPacking,
    val packed: List<LongRange>,
) {
    /** Folders and most links have none, and the files behind them do not need them. */
    val hasBytes get() = entry.packedSize != 0L || (entry.kind == ArchiveEntry.Kind.File && entry.size > 0)
}

/** One block of a rar, which is a row of them. [next] is where the one behind it starts. */
internal sealed interface RarBlock {
    val next: Long

    /** What a volume starts with: whether it [isFirst] of its set, and its [number] from 0 on when it says that. */
    class Start(
        val isFirst: Boolean,
        val number: Long?,
        override val next: Long,
    ) : RarBlock

    /** A file, folder or link. One that goes on in the next volume has a block in each. */
    class File(
        val entry: ArchiveEntry,
        val packing: RarPacking,
        val packed: LongRange,
        val startsBefore: Boolean,
        val goesOn: Boolean,
    ) : RarBlock {
        override val next get() = packed.last + 1
    }

    /** The last one of a volume, whose [number] is `null` when it does not say. */
    class End(
        val hasNextVolume: Boolean,
        val number: Long?,
        override val next: Long,
    ) : RarBlock

    /** Comments, recovery data and such. */
    class Other(
        override val next: Long,
    ) : RarBlock
}

/** Reads the blocks of one of the two kinds of rar. */
internal interface RarBlocks {
    /** Whether the volume that was started ends with a [RarBlock.End]. */
    val hasEnd: Boolean

    fun read(at: Long): RarBlock
}

/**
 * Finds out what the rar in [source], of [size] bytes, holds, from block to block. libarchive could tell too, but it
 * would unpack all of a solid rar for that, takes names through the system's locale, and has no way to say what kind
 * of rar it cannot read. All it answers is checked again when a file is read.
 */
internal class RarList(
    private val source: SeekableSource,
    private val size: Long,
) {
    private val items = mutableListOf<RarItem>()

    /** The file that goes on in the next volume, as far as it is known. */
    private var open: RarItem? = null

    /** Where the bytes of [open] are. One list for all: a small archive can have a file in 100,000 parts. */
    private var parts = mutableListOf<LongRange>()

    fun read(): List<RarItem> {
        var start: Long? = 0L
        var number = 0L
        while (start != null) start = readVolume(start, number++)
        if (open != null) damaged("The rest of a file is missing")
        return items
    }

    /** Reads the volume at [start], and answers where the next one starts. */
    private fun readVolume(
        start: Long,
        number: Long,
    ): Long? {
        val (blocks, entries) = startOf(start, number)
        var at = entries
        while (at < size) {
            val block = blocks.read(at)
            if (block.next !in at + 1..size) damaged("A block does not fit in the file")
            when (block) {
                is RarBlock.File -> add(block)
                is RarBlock.End -> return endOf(block, number)
                is RarBlock.Start -> damaged("A second start")
                is RarBlock.Other -> Unit
            }
            at = block.next
        }
        if (blocks.hasEnd) damaged("No end")
        return null
    }

    /** What reads the volume at [start], and where its first entry is. */
    private fun startOf(
        start: Long,
        number: Long,
    ): Pair<RarBlocks, Long> {
        val signature = bytesAt(start, minOf(RAR_5_SIGNATURE.size.toLong(), size - start).toInt())
        val isRar5 = signature.contentEquals(RAR_5_SIGNATURE)
        if (!isRar5 && !signature.startsWith(RAR_4_SIGNATURE)) damaged("Not a rar")
        val blocks = if (isRar5) Rar5Blocks(::bytesAt) else Rar4Blocks(::bytesAt)
        val first = blocks.read(start + if (isRar5) RAR_5_SIGNATURE.size else RAR_4_SIGNATURE.size)
        val isInOrder = first is RarBlock.Start && first.isFirst == (number == 0L) && (first.number ?: number) == number
        if (!isInOrder) damaged("Not the volume $number")
        return blocks to first.next
    }

    private fun endOf(
        end: RarBlock.End,
        number: Long,
    ): Long? {
        if ((end.number ?: number) != number) damaged("Not the volume $number")
        return if (end.hasNextVolume) startAfter(end.next) else null
    }

    /** Where the next volume starts. Rar 5 fills some volumes up with zeros, to the size they were asked to have. */
    private fun startAfter(end: Long): Long {
        for (at in end until minOf(size, end + MAX_PADDING)) if (bytesAt(at, 1)[0] != 0.toByte()) return at
        damaged("The next volume is missing")
    }

    private fun add(block: RarBlock.File) {
        val before = open
        if (block.startsBefore != (before != null)) damaged("A part of a file is missing")
        if (before == null) parts = mutableListOf()
        parts += block.packed
        val item = before?.with(block) ?: RarItem(block.entry, block.packing, parts)
        open = item.takeIf { block.goesOn }
        if (!block.goesOn) items += item
    }

    /** Only the [last] part of a file has the checksum of all of it. */
    private fun RarItem.with(last: RarBlock.File): RarItem {
        if (last.entry.path != entry.path) damaged("The rest of a file is missing")
        if (last.packing::class != packing::class) damaged("Two kinds of rar")
        if (last.packing.isSolid != packing.isSolid) damaged("Two ways to pack one file")
        val whole =
            ArchiveEntry(
                path = entry.path,
                kind = entry.kind,
                size = last.entry.size,
                packedSize = (entry.packedSize ?: 0) plusUpToMax (last.entry.packedSize ?: 0),
                modified = entry.modified,
                crc = last.entry.crc,
                isLocked = entry.isLocked,
            )
        return RarItem(whole, last.packing, packed)
    }

    private fun bytesAt(
        at: Long,
        count: Int,
    ): ByteArray {
        if (count < 0 || at > size - count) damaged("A header is cut off")
        val bytes = ByteBuffer.allocate(count)
        source.position(at)
        IOUtils.readFully(source, bytes)
        return bytes.array()
    }

    private fun ByteArray.startsWith(other: ByteArray) = size >= other.size && copyOf(other.size).contentEquals(other)

    private companion object {
        /** Far more than was ever seen, which is about 100 bytes. */
        const val MAX_PADDING = 64L * 1024
    }
}

/** The reason is for whoever debugs this: the user is only told that the archive is damaged or not complete. */
internal fun damaged(why: String): Nothing = throw IOException(why)

/** Neither libarchive nor any other free library unlocks one. */
internal fun lockedRar(): Nothing = throw FsErrorException(FsError.PasswordNotSupported)

/** [bytes] to read from the start on; past their end that throws, which [readingArchive] takes for damage. */
internal fun headerOf(bytes: ByteArray): ByteBuffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)

internal fun ByteBuffer.byte(): Int = get().toInt() and BYTE_MASK

internal fun ByteBuffer.short16(): Int = short.toInt() and SHORT_MASK

internal fun ByteBuffer.int32(): Long = int.toLong() and INT_MASK

internal fun ByteBuffer.bytes(count: Int): ByteArray {
    if (count !in 0..remaining()) damaged("A header is cut off")
    return ByteArray(count).also { get(it) }
}

internal val LongRange.length: Long get() = last - first + 1

internal infix fun Int.has(flag: Int): Boolean = this and flag != 0

internal const val SHORT_MASK = 0xFFFF
private const val INT_MASK = 0xFFFF_FFFFL
