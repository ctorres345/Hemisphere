package io.github.ctorres345.hemisphere.core.archive

import io.github.ctorres345.hemisphere.core.fs.FsErrorException
import io.github.ctorres345.hemisphere.core.fs.SeekableSource
import io.github.ctorres345.hemisphere.core.fs.fsErrorOf
import io.github.ctorres345.hemisphere.core.model.FsError
import java.io.IOException
import java.nio.ByteBuffer

/**
 * [source] with its failures marked as `FsErrorException`, so that a pulled card is not taken for a damaged file:
 * whatever else goes wrong while a format reads is then about the archive itself. See [readingArchive].
 */
internal class MarkedSource(
    private val source: SeekableSource,
) : SeekableSource by source {
    override fun read(into: ByteBuffer): Int = marked { source.read(into) }

    override fun position(): Long = marked { source.position() }

    override fun position(newPosition: Long): SeekableSource = apply { marked { source.position(newPosition) } }

    override fun size(): Long = marked { source.size() }

    private inline fun <T> marked(block: () -> T): T =
        try {
            block()
        } catch (e: IOException) {
            throw FsErrorException(fsErrorOf(e))
        }
}

/** Runs [block], which reads an archive through a [MarkedSource]. It fails only with `FsErrorException`. */
internal inline fun <T> readingArchive(block: () -> T): T =
    try {
        block()
    } catch (e: IOException) {
        throw generateSequence<Throwable>(e) { it.cause }.firstNotNullOfOrNull { it as? FsErrorException }
            ?: FsErrorException(FsError.Damaged)
    } catch (
        // An archive made to break its reader can fail in any way; it must not take the app with it.
        @Suppress("TooGenericExceptionCaught", "SwallowedException") e: RuntimeException,
    ) {
        throw FsErrorException(FsError.Damaged)
    }
