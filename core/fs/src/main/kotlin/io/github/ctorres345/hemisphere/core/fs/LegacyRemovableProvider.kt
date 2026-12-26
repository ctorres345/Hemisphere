package io.github.ctorres345.hemisphere.core.fs

import io.github.ctorres345.hemisphere.core.model.Capabilities
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.VolumeId
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import java.time.Instant

/**
 * An SD card or USB drive on Android 8 to 10 (architecture §3): [paths] lists, stats and reads it
 * by path, which is several times faster than SAF, and [saf] (its volume-root grant) makes every
 * change, since the legacy storage permission cannot write to removable storage. Without a grant
 * ([saf] `null`) every change is `ReadOnly`.
 *
 * Before a rename, move, delete or overwrite of an entry that exists, the path view and SAF must
 * agree on it (same name, kind and file size): a SAF id that points at another file fails with `Io`
 * and changes nothing.
 */
internal class LegacyRemovableProvider(
    private val paths: FileSystemProvider,
    private val saf: FileSystemProvider?,
) : FileSystemProvider,
    SharesFiles {
    override val capabilities: Capabilities =
        (saf?.capabilities ?: Capabilities.NONE).copy(randomAccess = true, watch = false)

    override fun list(dir: FsPath): Flow<FsResult<List<Entry>>> = paths.list(dir)

    override suspend fun childNames(dir: FsPath): FsResult<List<String>> = paths.childNames(dir)

    override suspend fun stat(path: FsPath): FsResult<Entry> = paths.stat(path)

    override suspend fun openRead(
        path: FsPath,
        offset: Long,
    ): FsResult<Source> = paths.openRead(path, offset)

    override suspend fun openRandomAccess(path: FsPath): FsResult<SeekableSource> = paths.openRandomAccess(path)

    /** The document, as SAF is what this volume is shared through; by path without a grant or when SAF differs. */
    override suspend fun shareSource(path: FsPath): FsResult<ShareSource> {
        val document = saf?.let { agreed(it, path) { it.shareSourceOf(path) } }
        return if (document is FsResult.Ok) document else paths.shareSourceOf(path)
    }

    /** By path, as every read here. */
    override suspend fun ownSource(path: FsPath): FsResult<ShareSource> = paths.ownSourceOf(path)

    override suspend fun openWrite(
        path: FsPath,
        mode: WriteMode,
        sizeHint: Long?,
    ): FsResult<Sink> =
        writable { saf ->
            if (mode == WriteMode.Create) {
                saf.openWrite(path, mode, sizeHint)
            } else {
                agreed(saf, path, missingIsFine = true) { saf.openWrite(path, mode, sizeHint) }
            }
        }

    override suspend fun createDirectory(path: FsPath): FsResult<Entry> = writable { it.createDirectory(path) }

    override suspend fun rename(
        path: FsPath,
        newName: String,
    ): FsResult<Entry> = writable { saf -> agreed(saf, path) { saf.rename(path, newName) } }

    override suspend fun move(
        from: FsPath,
        to: FsPath,
    ): FsResult<Entry> = writable { saf -> agreed(saf, from) { saf.move(from, to) } }

    override suspend fun replace(
        from: FsPath,
        to: FsPath,
    ): FsResult<Entry> = writable { saf -> agreed(saf, from) { agreed(saf, to) { saf.replace(from, to) } } }

    override suspend fun copy(
        from: FsPath,
        to: FsPath,
    ): FsResult<Entry> = writable { it.copy(from, to) }

    override suspend fun setTimes(
        path: FsPath,
        modified: Instant,
    ): FsResult<Unit> = writable { it.setTimes(path, modified) }

    override suspend fun freeSpace(volume: VolumeId): FsResult<Long?> = paths.freeSpace(volume)

    override suspend fun delete(path: FsPath): FsResult<Unit> =
        writable { saf -> agreed(saf, path) { saf.delete(path) } }

    override suspend fun isLink(path: FsPath): Boolean = paths.isLink(path)

    override fun observe(dir: FsPath): Flow<Unit> = emptyFlow()

    private inline fun <T> writable(block: (FileSystemProvider) -> FsResult<T>): FsResult<T> =
        saf?.let(block) ?: FsResult.Err(FsError.ReadOnly)

    /**
     * Runs [change] only when the path view and SAF see the same entry at [path]. With
     * [missingIsFine], an entry that neither side has is fine too (an overwrite that creates).
     */
    private suspend inline fun <T> agreed(
        saf: FileSystemProvider,
        path: FsPath,
        missingIsFine: Boolean = false,
        change: () -> FsResult<T>,
    ): FsResult<T> {
        val (byPath, bySaf) =
            coroutineScope {
                val bySaf = async { saf.stat(path) }
                paths.stat(path) to bySaf.await()
            }
        val same =
            when {
                byPath is FsResult.Ok && bySaf is FsResult.Ok -> sameEntry(byPath.value, bySaf.value)
                else -> missingIsFine && byPath.isNotFound() && bySaf.isNotFound()
            }
        return when {
            same -> change()
            byPath is FsResult.Err && !byPath.isNotFound() -> byPath
            bySaf is FsResult.Err && !bySaf.isNotFound() -> bySaf
            byPath.isNotFound() && bySaf.isNotFound() -> FsResult.Err(FsError.NotFound)
            else -> FsResult.Err(FsError.Io("the path and SAF disagree on ${path.name}"))
        }
    }

    private fun sameEntry(
        byPath: Entry,
        bySaf: Entry,
    ): Boolean =
        byPath.name == bySaf.name &&
            byPath.kind == bySaf.kind &&
            (byPath.kind == Entry.Kind.Folder || byPath.size == bySaf.size)

    private fun FsResult<*>.isNotFound(): Boolean = this is FsResult.Err && error == FsError.NotFound
}
