package io.github.ctorres345.hemisphere.core.data.text

import io.github.ctorres345.hemisphere.core.fs.FileSystemProvider
import io.github.ctorres345.hemisphere.core.fs.Sink
import io.github.ctorres345.hemisphere.core.fs.Source
import io.github.ctorres345.hemisphere.core.fs.WriteMode
import io.github.ctorres345.hemisphere.core.fs.fsErrorOf
import io.github.ctorres345.hemisphere.core.model.FileVersion
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.andThen
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.security.MessageDigest

private const val CHUNK = 64 * 1024

private fun MessageDigest.hex(): String = digest().joinToString("") { "%02x".format(it) }

internal fun ByteArray.sha256(): String = MessageDigest.getInstance("SHA-256").also { it.update(this) }.hex()

internal fun ByteArray.version() = FileVersion(sha256())

/** All of the file at [path], of [size] when it is known, or `FileTooLarge` above [maxBytes]. Blocks. */
internal suspend fun FileSystemProvider.readAll(
    path: FsPath,
    maxBytes: Int,
    size: Long?,
): FsResult<ByteArray> =
    openRead(path).andThen { source ->
        source.reading {
            val all = ByteArrayOutputStream(size?.coerceIn(0, maxBytes.toLong())?.toInt() ?: CHUNK)
            forEachChunk { chunk, count ->
                all.write(chunk, 0, count)
                all.size() <= maxBytes
            }
            if (all.size() > maxBytes) FsResult.Err(FsError.FileTooLarge) else FsResult.Ok(all.toByteArray())
        }
    }

/** What the file at [path] holds now, whatever its size. Blocks. */
internal suspend fun FileSystemProvider.versionOf(path: FsPath): FsResult<FileVersion> =
    openRead(path).andThen { source ->
        source.reading {
            val digest = MessageDigest.getInstance("SHA-256")
            forEachChunk { chunk, count ->
                digest.update(chunk, 0, count)
                true
            }
            FsResult.Ok(FileVersion(digest.hex()))
        }
    }

/** Makes the new file [path] with [bytes], which are on storage when this returns. Blocks. */
internal suspend fun FileSystemProvider.writeNew(
    path: FsPath,
    bytes: ByteArray,
): FsResult<Unit> =
    openWrite(path, WriteMode.Create, bytes.size.toLong()).andThen { sink: Sink ->
        try {
            sink.use { it.write(bytes) }
            FsResult.Ok(Unit)
        } catch (e: IOException) {
            FsResult.Err(fsErrorOf(e))
        }
    }

private inline fun <T> Source.reading(block: Source.() -> FsResult<T>): FsResult<T> =
    try {
        use { it.block() }
    } catch (e: IOException) {
        FsResult.Err(fsErrorOf(e))
    }

/** Gives each part read to [onChunk], until the end or until that answers false. */
private inline fun Source.forEachChunk(onChunk: (ByteArray, Int) -> Boolean) {
    val chunk = ByteArray(CHUNK)
    var count = read(chunk)
    while (count >= 0 && onChunk(chunk, count)) count = read(chunk)
}
