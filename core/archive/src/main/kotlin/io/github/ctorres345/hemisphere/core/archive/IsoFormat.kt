package io.github.ctorres345.hemisphere.core.archive

import io.github.ctorres345.hemisphere.core.fs.FsErrorException
import io.github.ctorres345.hemisphere.core.fs.SeekableSource
import io.github.ctorres345.hemisphere.core.model.ArchivePassword
import io.github.ctorres345.hemisphere.core.model.FsError
import java.io.InputStream
import java.io.SequenceInputStream
import java.nio.ByteBuffer
import java.util.Collections

/**
 * The image of a disc with an ISO 9660 file system, with the long names of Rock Ridge or else of Joliet when it has
 * them. Nothing in it is packed, so a file is a few ranges of the image. An image of another kind of disc (UDF only,
 * or that of a game console) is `Unsupported`.
 */
internal object IsoFormat : ArchiveFormat {
    override fun open(
        source: SeekableSource,
        name: String,
        password: ArchivePassword?,
    ): ArchiveReader {
        val image = IsoImage(ListBudget(BufferedSource(source), MAX_READ), source.size())
        val files = IsoFolders(image, volumeOf(image), maxListBytes(Runtime.getRuntime().maxMemory())).read()
        return IsoReader(source, files)
    }

    /** The list of the disc's volumes starts at sector 16 and is short. */
    private fun volumeOf(image: IsoImage): IsoVolume {
        val volumes =
            generateSequence(FIRST_VOLUME) { it + 1 }
                .take(MAX_VOLUMES)
                .map { image.volumeAt(it) }
                .takeWhile { it != null }
                .filterNotNull()
                .toList()
        val main = volumes.firstOrNull { it.type == MAIN_VOLUME }
        // Rock Ridge has the whole name of a file, Joliet its first 64 letters.
        val joliet = volumes.firstOrNull { it.type == EXTRA_VOLUME && it.hasJolietNames }
        return when {
            // A file too short for any disc is not one that another app could read either.
            main == null -> throw FsErrorException(
                if (image.size >
                    SHORTEST_DISC
                ) {
                    FsError.Unsupported
                } else {
                    FsError.Damaged
                },
            )

            joliet == null || image.rockRidgeSkip(main) != null -> main

            else -> joliet
        }
    }

    /** Each folder takes a sector or more, most of it empty: this is time, not memory. Enough for 16,000 of them. */
    private const val MAX_READ = 32L * 1024 * 1024
    private const val FIRST_VOLUME = 16
    private const val MAX_VOLUMES = 64
    private const val MAIN_VOLUME = 1
    private const val EXTRA_VOLUME = 2
    private const val SHORTEST_DISC = (FIRST_VOLUME + 2L) * IsoImage.SECTOR
}

/** One file system on the disc: its [type], the size of its blocks, and where its top folder is. */
internal class IsoVolume(
    val type: Int,
    val blockSize: Int,
    val hasJolietNames: Boolean,
    rootOf: () -> IsoRecord,
) {
    val root by lazy(rootOf)
}

/** The bytes of an image that hold its list of files. */
internal class IsoImage(
    private val source: SeekableSource,
    val size: Long,
) {
    /** The [count] bytes at [position]; damaged when the image ends before them. */
    fun bytesAt(
        position: Long,
        count: Int,
    ): ByteBuffer {
        if (position + count > size) throw FsErrorException(FsError.Damaged)
        return source.bytesAt(position, count)
    }

    /** The volume that [sector] describes, or `null` when it describes none or ends their list. */
    fun volumeAt(sector: Int): IsoVolume? {
        val position = sector * SECTOR
        val bytes = if (position + SECTOR > size) null else bytesAt(position, SECTOR.toInt())
        return bytes
            ?.takeIf { String(it.array(), 1, MARK.length, Charsets.US_ASCII) == MARK && it.byteAt(0) != LAST_VOLUME }
            ?.let(::volumeIn)
    }

    private fun volumeIn(bytes: ByteBuffer): IsoVolume {
        val blockSize = bytes.getShort(BLOCK_SIZE_AT).toInt()
        return IsoVolume(
            type = bytes.byteAt(0),
            blockSize = blockSize.takeIf { it in BLOCK_SIZES } ?: SECTOR.toInt(),
            // Only looked for in a volume that is read: the one a computer starts from has none.
            rootOf = { isoRecordAt(bytes, ROOT_AT) ?: throw FsErrorException(FsError.Damaged) },
            // The three levels of Joliet, by the letters they allow.
            hasJolietNames =
                bytes.byteAt(LETTERS_AT) == '%'.code && bytes.byteAt(LETTERS_AT + 1) == '/'.code &&
                    bytes.byteAt(LETTERS_AT + 2).toChar() in "@CE",
        )
    }

    /**
     * How many bytes stand before the Rock Ridge fields of each record of [volume], as the first record of its top
     * folder says; `null` when it has no such fields.
     */
    fun rockRidgeSkip(volume: IsoVolume): Int? {
        val top = bytesAt(volume.root.block * volume.blockSize, minOf(volume.root.size, SECTOR).toInt())
        val self = isoRecordAt(top, 0) ?: return null
        val extra = self.extra
        // Behind the fields of a CD-ROM XA disc, when it is one.
        return listOf(0, XA_LENGTH).firstNotNullOfOrNull { at ->
            val isMarked =
                extra.size >= at + SP_LENGTH && extra[at] == 'S'.code.toByte() && extra[at + 1] == 'P'.code.toByte()
            if (isMarked) extra[at + SP_SKIP_AT].toInt() and BYTE_MASK else null
        }
    }

    companion object {
        const val SECTOR = 2048L
        private const val MARK = "CD001"
        private const val LAST_VOLUME = 255
        private const val LETTERS_AT = 88
        private const val BLOCK_SIZE_AT = 128
        private const val ROOT_AT = 156
        private const val XA_LENGTH = 14
        private const val SP_LENGTH = 7
        private const val SP_SKIP_AT = 6
        private val BLOCK_SIZES = listOf(512, 1024, 2048)
    }
}

/** A file of an image and the [ranges] its bytes are in, one behind the other. */
internal class IsoFile(
    val entry: ArchiveEntry,
    val ranges: List<LongRange>,
)

private class IsoReader(
    private val source: SeekableSource,
    files: List<IsoFile>,
) : ArchiveReader {
    private val rangesOf = files.associateTo(LinkedHashMap()) { it.entry to it.ranges }

    override val entries = rangesOf.keys.toList()

    override fun read(
        entry: ArchiveEntry,
        isWantedLater: (ArchiveEntry) -> Boolean,
    ): InputStream {
        val parts = rangesOf.getValue(entry).map { PartStream(source, it.first, it.last + 1) }
        return SequenceInputStream(Collections.enumeration(parts))
    }

    override fun close() = source.close()
}

/** The byte at [at], as a number from 0 to 255. */
internal fun ByteBuffer.byteAt(at: Int): Int = get(at).toInt() and BYTE_MASK
