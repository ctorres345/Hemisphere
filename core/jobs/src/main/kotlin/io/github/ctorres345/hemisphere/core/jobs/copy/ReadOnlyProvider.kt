package io.github.ctorres345.hemisphere.core.jobs.copy

import io.github.ctorres345.hemisphere.core.fs.FileSystemProvider
import io.github.ctorres345.hemisphere.core.fs.Sink
import io.github.ctorres345.hemisphere.core.fs.WriteMode
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.VolumeId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import java.time.Instant

/** What a copy can read and nothing can change: files that are on no volume of their own. */
internal abstract class ReadOnlyProvider : FileSystemProvider {
    override suspend fun isLink(path: FsPath): Boolean = false

    override fun observe(dir: FsPath): Flow<Unit> = emptyFlow()

    override suspend fun freeSpace(volume: VolumeId): FsResult<Long?> = FsResult.Ok(null)

    override suspend fun openWrite(
        path: FsPath,
        mode: WriteMode,
        sizeHint: Long?,
    ): FsResult<Sink> = readOnly

    override suspend fun createDirectory(path: FsPath): FsResult<Entry> = readOnly

    override suspend fun rename(
        path: FsPath,
        newName: String,
    ): FsResult<Entry> = readOnly

    override suspend fun move(
        from: FsPath,
        to: FsPath,
    ): FsResult<Entry> = readOnly

    override suspend fun copy(
        from: FsPath,
        to: FsPath,
    ): FsResult<Entry> = readOnly

    override suspend fun setTimes(
        path: FsPath,
        modified: Instant,
    ): FsResult<Unit> = readOnly

    override suspend fun delete(path: FsPath): FsResult<Unit> = readOnly

    private companion object {
        val readOnly = FsResult.Err(FsError.ReadOnly)
    }
}
