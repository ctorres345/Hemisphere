package io.github.ctorres345.hemisphere.core.domain.details

import io.github.ctorres345.hemisphere.core.fs.FileSystemProvider
import io.github.ctorres345.hemisphere.core.fs.IoDispatcher
import io.github.ctorres345.hemisphere.core.fs.Source
import io.github.ctorres345.hemisphere.core.fs.VolumeRepository
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.yield
import java.io.IOException
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.CRC32
import javax.inject.Inject

/**
 * The CRC32, MD5, SHA-1 and SHA-256 of a file, all from one read of it. The file is read a little at a time, so its
 * size makes no difference to the memory this takes. The last value says how it ended. Cancelling the collector stops
 * the read.
 */
class ReadChecksumsUseCase
    @Inject
    constructor(
        private val volumes: VolumeRepository,
        @param:IoDispatcher private val ioDispatcher: CoroutineDispatcher,
    ) {
        operator fun invoke(file: FsPath): Flow<ChecksumProgress> =
            flow {
                volumes.awaitVolume(file.volume)
                val last =
                    when (val provider = volumes.providerFor(file.volume)) {
                        is FsResult.Ok -> read(provider.value, file)
                        is FsResult.Err -> ChecksumProgress.Failed(provider.error)
                    }
                emit(last)
            }.conflate().flowOn(ioDispatcher)

        private suspend fun FlowCollector<ChecksumProgress>.read(
            provider: FileSystemProvider,
            file: FsPath,
        ): ChecksumProgress =
            when (val before = provider.stat(file)) {
                is FsResult.Err -> {
                    ChecksumProgress.Failed(before.error)
                }

                is FsResult.Ok -> {
                    when (val source = provider.openRead(file)) {
                        is FsResult.Err -> ChecksumProgress.Failed(source.error)
                        is FsResult.Ok -> digest(source.value, before.value) { provider.stat(file) }
                    }
                }
            }

        /** What came of reading [source], the file as it was [before]. [look] says what it is after that. */
        private suspend fun FlowCollector<ChecksumProgress>.digest(
            source: Source,
            before: Entry,
            look: suspend () -> FsResult<Entry>,
        ): ChecksumProgress {
            val digests = Digests()
            val failure =
                try {
                    source.use { readAll(it, before.size, digests) }
                    null
                } catch (e: IOException) {
                    e
                }
            val after = look()
            return when {
                after is FsResult.Err -> ChecksumProgress.Failed(after.error)
                (after as FsResult.Ok).value.differsFrom(before) -> ChecksumProgress.Changed
                failure != null -> ChecksumProgress.Failed(FsError.Io(failure.message))
                before.size.let { it != null && it != digests.read } -> ChecksumProgress.Changed
                else -> ChecksumProgress.Done(digests.finish())
            }
        }

        private fun Entry.differsFrom(before: Entry) = size != before.size || modified != before.modified

        /** Reads [source] to its end, or a little past [total]: a file that grows is given up at once. */
        private suspend fun FlowCollector<ChecksumProgress>.readAll(
            source: Source,
            total: Long?,
            digests: Digests,
        ) {
            val buffer = ByteArray(BUFFER_BYTES)
            var count = 0
            while (count >= 0 && (total == null || digests.read <= total)) {
                digests.add(buffer, count)
                // Ends here when the collector is gone, and lets it see how far this is.
                yield()
                emit(ChecksumProgress.Reading(digests.read, total))
                count = source.read(buffer)
            }
        }

        private companion object {
            const val BUFFER_BYTES = 256 * 1024
        }
    }

/** The four checksums of the bytes that were [add]ed. */
private class Digests {
    private val crc = CRC32()
    private val others =
        mapOf(ChecksumKind.Md5 to "MD5", ChecksumKind.Sha1 to "SHA-1", ChecksumKind.Sha256 to "SHA-256")
            .mapValues { (_, name) -> MessageDigest.getInstance(name) }

    /** How many bytes there were. */
    var read = 0L
        private set

    fun add(
        bytes: ByteArray,
        count: Int,
    ) {
        crc.update(bytes, 0, count)
        others.values.forEach { it.update(bytes, 0, count) }
        read += count
    }

    fun finish(): Checksums {
        val first = mapOf(ChecksumKind.Crc32 to "%08x".format(Locale.ROOT, crc.value))
        return Checksums(first + others.mapValues { (_, digest) -> digest.digest().toHex() })
    }

    private fun ByteArray.toHex() = joinToString("") { "%02x".format(Locale.ROOT, it) }
}
