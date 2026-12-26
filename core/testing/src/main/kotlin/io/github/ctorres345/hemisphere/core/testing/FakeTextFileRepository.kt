package io.github.ctorres345.hemisphere.core.testing

import io.github.ctorres345.hemisphere.core.data.text.FileWriteResult
import io.github.ctorres345.hemisphere.core.data.text.StoredFile
import io.github.ctorres345.hemisphere.core.data.text.TextFileRepository
import io.github.ctorres345.hemisphere.core.model.FileVersion
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.VolumeId
import kotlinx.coroutines.CompletableDeferred

/** Text files in memory. The version of a file is its bytes as text. */
class FakeTextFileRepository : TextFileRepository {
    val files = HashMap<FsPath, ByteArray>()

    /** Files that open as ones the app cannot change. */
    val readOnly = HashSet<FsPath>()

    /** What the next save returns, instead of saving. */
    var nextWrite: FileWriteResult? = null

    /** Each read or save waits for it. */
    var gate: CompletableDeferred<Unit>? = null

    override suspend fun read(
        path: FsPath,
        maxBytes: Int,
    ): FsResult<StoredFile> {
        gate?.await()
        val bytes = files[path]
        return when {
            bytes == null -> FsResult.Err(FsError.NotFound)
            bytes.size > maxBytes -> FsResult.Err(FsError.FileTooLarge)
            else -> FsResult.Ok(StoredFile(bytes, bytes.version(), path in readOnly))
        }
    }

    override suspend fun write(
        path: FsPath,
        bytes: ByteArray,
        version: FileVersion?,
    ): FileWriteResult {
        gate?.await()
        val planned = nextWrite
        nextWrite = null
        return when {
            planned != null -> planned
            version != null && files[path]?.version() != version -> FileWriteResult.Changed
            else -> FileWriteResult.Written(bytes.version()).also { files[path] = bytes }
        }
    }

    override suspend fun create(
        path: FsPath,
        bytes: ByteArray,
    ): FileWriteResult =
        if (path in files) FileWriteResult.Failed(FsError.AlreadyExists) else write(path, bytes, version = null)

    override suspend fun settle(volume: VolumeId): Boolean = true

    private fun ByteArray.version() = FileVersion(toString(Charsets.ISO_8859_1))
}
