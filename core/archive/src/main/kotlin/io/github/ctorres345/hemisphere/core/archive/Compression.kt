package io.github.ctorres345.hemisphere.core.archive

import io.github.ctorres345.hemisphere.core.fs.FsErrorException
import io.github.ctorres345.hemisphere.core.fs.SeekableSource
import io.github.ctorres345.hemisphere.core.model.FsError
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream
import java.io.FilterInputStream
import java.io.InputStream
import java.nio.channels.Channels
import java.time.Instant

/** The ways to pack one stream of bytes (ADR 0004). A file may hold several packed parts, one behind the other. */
internal enum class Compression(
    private val open: (InputStream) -> InputStream,
) {
    Gzip({ GzipCompressorInputStream(it, true) }),
    Bzip2({ BZip2CompressorInputStream(it, true) }),
    Xz({ XZCompressorInputStream(it, true, unpackingLimitKiB(Runtime.getRuntime().maxMemory())) }),
    ;

    /** All that is packed in [source], from its start. Closing it leaves [source] open. */
    fun unpack(source: SeekableSource): UnpackedStream {
        val size = source.size()
        source.position(0)
        val packed = Channels.newInputStream(BufferedSource(source))
        val unpacked = open(packed.leftOpen())
        return UnpackedStream(unpacked, size, modified = (unpacked as? GzipCompressorInputStream)?.modified())
    }
}

/** When the file was packed or last changed, as gzip notes it. 0 means that it was not told. */
private fun GzipCompressorInputStream.modified(): Instant? = metaData.modificationInstant.takeIf { it > Instant.EPOCH }

/**
 * How much memory unpacking may take for an app that has [heap] bytes: not all, as the app needs some itself. For
 * 256 MB that is enough for all that 7-Zip and xz make unless told to use more.
 */
internal fun unpackingLimitKiB(heap: Long): Int =
    (heap / KIB * UNPACKING_SHARE).toLong().coerceAtMost(Int.MAX_VALUE.toLong()).toInt()

private const val UNPACKING_SHARE = 0.66
internal const val KIB = 1024L

/**
 * What an archive of [archiveSize] bytes unpacks to. It fails with `Unsafe` once that is far more than such an archive
 * can really hold: without a list, this is where a bomb shows.
 */
internal class UnpackedStream(
    private val unpacked: InputStream,
    private val archiveSize: Long,
    val modified: Instant?,
) : InputStream() {
    var count = 0L
        private set

    override fun read(): Int = unpacked.read().also { if (it >= 0) add(1) }

    override fun read(
        bytes: ByteArray,
        offset: Int,
        length: Int,
    ): Int = unpacked.read(bytes, offset, length).also { if (it > 0) add(it) }

    private fun add(read: Int) {
        count += read
        if (growsTooMuch(count, archiveSize)) throw FsErrorException(FsError.Unsafe)
    }

    override fun close() = unpacked.close()
}

/** The same bytes, but closing them does not close this stream. */
internal fun InputStream.leftOpen(): InputStream =
    object : FilterInputStream(this) {
        override fun close() = Unit
    }

/** Reads all that is left. */
internal fun InputStream.passOver() {
    val passed = ByteArray(COPY_PART)
    while (read(passed) >= 0) Unit
}

internal const val COPY_PART = 64 * 1024
