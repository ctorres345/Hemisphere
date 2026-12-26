package io.github.ctorres345.hemisphere.core.archive

import io.github.ctorres345.hemisphere.core.fs.FsErrorException
import io.github.ctorres345.hemisphere.core.fs.SeekableSource
import io.github.ctorres345.hemisphere.core.fs.fsErrorOf
import io.github.ctorres345.hemisphere.core.model.FsError
import org.apache.commons.compress.MemoryLimitException
import org.tukaani.xz.UnsupportedOptionsException
import java.io.IOException
import java.nio.ByteBuffer
import java.util.concurrent.CancellationException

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

/**
 * Runs [block], which reads an archive through a [MarkedSource]. It fails only with `FsErrorException`, or with the
 * `CancellationException` a source throws to end the reading.
 */
internal inline fun <T> readingArchive(block: () -> T): T =
    try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: IOException) {
        throw knownFailure(e)
    } catch (
        // An archive made to break its reader can fail in any way; it must not take the app with it.
        @Suppress("TooGenericExceptionCaught", "SwallowedException") e: RuntimeException,
    ) {
        throw FsErrorException(FsError.Damaged)
    } catch (
        @Suppress("SwallowedException") e: StackOverflowError, // headers nested without end
    ) {
        throw FsErrorException(FsError.Damaged)
    } catch (
        // It asked for one more large block than there is room for; the ones it had are garbage from here on.
        @Suppress("SwallowedException") e: OutOfMemoryError,
    ) {
        throw FsErrorException(FsError.TooMuchMemory)
    }

/** The reason named anywhere in [failure]'s causes, else that the archive is damaged. */
internal fun knownFailure(failure: IOException): FsErrorException =
    generateSequence<Throwable>(failure) { it.cause }.firstNotNullOfOrNull {
        when (it) {
            is FsErrorException -> it
            is MemoryLimitException -> FsErrorException(FsError.TooMuchMemory)
            is UnsupportedOptionsException, is IllegalArgumentException -> xzFailure(it.message.orEmpty())
            else -> null
        }
    } ?: FsErrorException(FsError.Damaged)

/** XZ for Java compares no limit for a dictionary of 2 GiB or more: it only says that it can't. `null` if unknown. */
private fun xzFailure(message: String): FsErrorException? =
    when {
        XZ_TOO_LARGE.any(message::startsWith) -> FsErrorException(FsError.TooMuchMemory)
        message.startsWith("Unsupported XZ filter") -> FsErrorException(FsError.Unsupported)
        else -> null
    }

private val XZ_TOO_LARGE =
    listOf("Unsupported dictionary size", "LZMA dictionary is too big", "Unsupported LZMA2 properties")
