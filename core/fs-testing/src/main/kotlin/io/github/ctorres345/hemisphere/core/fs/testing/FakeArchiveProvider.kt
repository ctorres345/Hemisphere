package io.github.ctorres345.hemisphere.core.fs.testing

import io.github.ctorres345.hemisphere.core.fs.FileSystemProvider
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow

/** The inside of [archive], kept in [storage] as a volume of its own. With the file gone there is nothing in it. */
internal class FakeArchiveProvider(
    val storage: FileSystemProvider,
    private val archive: FsPath,
) : FileSystemProvider by storage {
    override fun list(dir: FsPath): Flow<FsResult<List<Entry>>> =
        flow {
            when (val file = storage.stat(archive)) {
                is FsResult.Err -> emit(file)
                is FsResult.Ok -> emitAll(storage.list(dir))
            }
        }

    override fun observe(dir: FsPath): Flow<Unit> = storage.observe(archive.parent())
}
