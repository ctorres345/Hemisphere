package io.github.ctorres345.hemisphere.core.archive

import io.github.ctorres345.hemisphere.core.fs.FsErrorException
import io.github.ctorres345.hemisphere.core.fs.ScratchSpace
import io.github.ctorres345.hemisphere.core.fs.SeekableSource
import io.github.ctorres345.hemisphere.core.model.ArchivePassword
import io.github.ctorres345.hemisphere.core.model.FsError
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.archivers.tar.TarConstants
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer

/**
 * Tar, through Apache Commons Compress, also packed as a whole with [compression], such as `tar.gz`. It has no list,
 * only a header in front of each file, so an archive is gone through once to find what it holds: all of it when it is
 * packed, else from header to header. [heap] is how much memory the app may use at most.
 */
internal class TarFormat(
    private val scratch: ScratchSpace,
    private val compression: Compression? = null,
    private val heap: Long = Runtime.getRuntime().maxMemory(),
) : ArchiveFormat {
    override fun open(
        source: SeekableSource,
        name: String,
        password: ArchivePassword?,
    ): ArchiveReader {
        fun tar() = ForwardTar(compression?.unpack(source) ?: JumpingStream(BufferedSource(source)), heap)

        val starts = tar().use { it.readList(source.size()) }
        return if (starts.values.all { it != null }) {
            StoredTarReader(source, starts)
        } else {
            val entries = starts.keys.toList()
            RunReader(entries, TarRun(source, ::tar, entries), scratch)
        }
    }
}

/** A tar whose files are all in [source] as they are, each from its place in [starts]. */
private class StoredTarReader(
    private val source: SeekableSource,
    private val starts: Map<ArchiveEntry, Long?>,
) : ArchiveReader {
    override val entries = starts.keys.toList()

    override fun read(
        entry: ArchiveEntry,
        isWantedLater: (ArchiveEntry) -> Boolean,
    ): InputStream {
        val start = checkNotNull(starts[entry])
        return PartStream(source, start, start + entry.size)
    }

    override fun close() = source.close()
}

/** The one run of a tar that can only be read from its start: every entry, as each is a step on the way. */
private class TarRun(
    private val source: SeekableSource,
    private val start: () -> ForwardTar,
    entries: List<ArchiveEntry>,
) : FileRuns {
    override val runs = listOf(entries)
    private val places = entries.withIndex().associate { (index, entry) -> entry to index }
    private var tar: ForwardTar? = null

    override fun open(file: ArchiveEntry): InputStream {
        val place = places.getValue(file)
        val current =
            tar?.takeIf { it.passed <= place }
                ?: run {
                    tar?.close()
                    start().also { tar = it }
                }
        while (current.passed <= place) current.next() ?: throw FsErrorException(FsError.Damaged)
        return current.content()
    }

    override fun close() {
        source.use { tar?.close() }
    }
}

/** The bytes of [source] from its start. While it [jumps], reading only moves on, and gives no bytes. */
private class JumpingStream(
    private val source: SeekableSource,
) : InputStream() {
    var jumps = false
    var position = 0L
        private set

    override fun read(): Int {
        val one = ByteArray(1)
        return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and BYTE_MASK
    }

    override fun read(
        bytes: ByteArray,
        offset: Int,
        length: Int,
    ): Int {
        val read =
            if (jumps) {
                minOf(length.toLong(), source.size() - position).toInt().takeIf { it > 0 } ?: -1
            } else {
                source.position(position).read(ByteBuffer.wrap(bytes, offset, length))
            }
        if (read > 0) position += read
        return read
    }
}

/**
 * What headers for all files behind them ("global") hold is kept, and Commons Compress goes through it again for every
 * file. Programs write one short comment there, so an archive with more is refused.
 */
private class LimitedTar(
    bytes: InputStream,
) : TarArchiveInputStream(bytes, TarConstants.DEFAULT_BLKSIZE, TarConstants.DEFAULT_RCDSIZE, null, LENIENT) {
    private var forAllLeft = MAX_FOR_ALL

    override fun read(
        bytes: ByteArray,
        offset: Int,
        length: Int,
    ): Int = super.read(bytes, offset, length).also { if (it > 0 && currentEntry?.isGlobalPaxHeader == true) add(it) }

    private fun add(read: Int) {
        forAllLeft -= read
        if (forAllLeft < 0) throw FsErrorException(FsError.Unsafe)
    }

    private companion object {
        /** A strange owner or date is no reason to refuse a file. */
        const val LENIENT = true
        const val MAX_FOR_ALL = 8 * 1024
    }
}

private class ForwardTar(
    private val bytes: InputStream,
    heap: Long,
) : InputStream() {
    private var count = 0L
    private var isInHeader = false
    private var headersLeft = heap / HEAP_SHARE / HEAP_PER_HEADER_BYTE
    private val maxHeader = heap / HEAP_SHARE / HEAP_PER_HOLE_LIST_BYTE
    private var headerLeft = 0L

    /** What fills up the last block of the file before. It is read along with a header, but takes no memory. */
    private var padding = 0L
    private val tar = LimitedTar(this)

    /** How many entries [next] gave. */
    var passed = 0
        private set

    fun next(): TarArchiveEntry? {
        if (passed > 0) passContent()
        isInHeader = true
        headersLeft += padding
        val headerStart = headersLeft - padding
        headerLeft = maxHeader + padding
        return nextOf(tar)?.also {
            isInHeader = false
            headersLeft += (headerStart - headersLeft - TarConstants.DEFAULT_RCDSIZE).coerceIn(0, NAME_BLOCKS)
            // One header can give a long name to all files behind it, and each gets a copy.
            headersLeft -= it.name.length
            if (headersLeft < 0) throw FsErrorException(FsError.Unsafe)
            passed++
            // The library passes over none behind a folder, whatever size it gives itself.
            padding = if (it.isDirectory) 0 else -it.size and (TarConstants.DEFAULT_RCDSIZE - 1L)
        }
    }

    /** Commons Compress 1.28 loses its place when a file has both a long name and many holes, as GNU tar notes them. */
    private fun nextOf(tar: TarArchiveInputStream): TarArchiveEntry? =
        try {
            tar.nextEntry
        } catch (e: IOException) {
            throw if (e.message.orEmpty().startsWith(LOST_IN_HOLES)) FsErrorException(FsError.Unsupported) else e
        }

    private fun passContent() {
        val jumping = bytes as? JumpingStream
        jumping?.jumps = true
        tar.passOver()
        jumping?.jumps = false
    }

    /** The bytes of the entry [next] gave. */
    fun content(): InputStream = tar.leftOpen()

    /**
     * Reads to the end, and gives every entry with the place its bytes start at, or `null` when they are not there as
     * they are. An archive of [archiveSize] bytes that would grow too much is given up as soon as it shows.
     */
    fun readList(archiveSize: Long): Map<ArchiveEntry, Long?> {
        val starts = LinkedHashMap<ArchiveEntry, Long?>()
        var size = 0L
        while (true) {
            val tarred = next() ?: break
            val stored = bytes as? JumpingStream
            val entry = entryOf(tarred, packedSize = stored?.let { tarred.size })
            starts[entry] = stored?.position.takeUnless { tarred.isSparse }
            size = size plusUpToMax entry.size
            if (growsTooMuch(size, archiveSize)) throw FsErrorException(FsError.Unsafe)
        }
        // A tar without entries still has its end, two blocks of zeros.
        if (starts.isEmpty() && count < 2 * TarConstants.DEFAULT_RCDSIZE) throw FsErrorException(FsError.Damaged)
        return starts
    }

    override fun read(): Int = bytes.read().also { if (it >= 0) add(1) }

    override fun read(
        bytes: ByteArray,
        offset: Int,
        length: Int,
    ): Int = this.bytes.read(bytes, offset, length).also { if (it > 0) add(it) }

    private fun add(read: Int) {
        count += read
        if (!isInHeader) return
        headersLeft -= read
        headerLeft -= read
        if (headersLeft < 0 || headerLeft < 0) throw FsErrorException(FsError.Unsafe)
    }

    override fun close() = bytes.close()

    private companion object {
        /** A third of the memory may go to all headers, and as much to the one that is read. */
        const val HEAP_SHARE = 3

        /** The shortest header has 512 bytes, and what is kept of it takes no more: 160,000 files for 256 MB. */
        const val HEAP_PER_HEADER_BYTE = 1

        /** A long name or an exact date takes two more blocks, which are mostly empty: they are not counted. */
        const val NAME_BLOCKS = 2L * TarConstants.DEFAULT_RCDSIZE

        /** A header can also list the holes of its file, each in as little as 4 bytes. Commons Compress takes 300. */
        const val HEAP_PER_HOLE_LIST_BYTE = 75

        const val LOST_IN_HOLES = "Corrupted TAR archive, sparse entry is invalid"
    }
}

private fun entryOf(
    tarred: TarArchiveEntry,
    packedSize: Long?,
): ArchiveEntry {
    // Only the sum shows that these are headers at all, and not some other file.
    if (!tarred.isCheckSumOK || tarred.realSize < 0) throw FsErrorException(FsError.Damaged)
    val isLink = tarred.isSymbolicLink || tarred.isLink
    return ArchiveEntry(
        path = tarred.name,
        kind =
            when {
                isLink || tarred.isDevice -> ArchiveEntry.Kind.Special
                tarred.isDirectory -> ArchiveEntry.Kind.Folder
                else -> ArchiveEntry.Kind.File
            },
        size = tarred.realSize,
        packedSize = packedSize,
        modified = tarred.lastModifiedTime?.toInstant(),
    )
}

private val TarArchiveEntry.isDevice get() = isCharacterDevice || isBlockDevice || isFIFO
