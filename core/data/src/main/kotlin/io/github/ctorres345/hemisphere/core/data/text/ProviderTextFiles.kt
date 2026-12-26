package io.github.ctorres345.hemisphere.core.data.text

import android.database.sqlite.SQLiteException
import io.github.ctorres345.hemisphere.core.fs.FileSystemProvider
import io.github.ctorres345.hemisphere.core.fs.VolumeRepository
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FileVersion
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.model.andThen
import io.github.ctorres345.hemisphere.core.model.archive
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.util.UUID

/**
 * Saves through the file's provider (architecture §3 "Text files"). A save runs to its end once it began, also when
 * its caller goes away, and holds the file's claim meanwhile, so no job works on a file that is half in place.
 */
internal class ProviderTextFiles(
    private val volumes: VolumeRepository,
    private val claims: FileClaims,
    private val journal: SaveJournal,
    private val ioDispatcher: CoroutineDispatcher,
) : TextFileRepository {
    private val settling = SaveSettler(volumes, journal)

    override suspend fun read(
        path: FsPath,
        maxBytes: Int,
    ): FsResult<StoredFile> =
        withContext(ioDispatcher) {
            settle { it.path == path.withoutRef() }
            providerOf(path).andThen { provider ->
                val read = provider.stat(path).andThen { provider.readKnown(path, it, maxBytes, volumes) }
                if (read is FsResult.Err) FsResult.Err(provider.reasonFor(read.error, path)) else read
            }
        }

    override suspend fun write(
        path: FsPath,
        bytes: ByteArray,
        version: FileVersion?,
    ): FileWriteResult =
        claimed(path) { provider ->
            val now = provider.versionOf(path)
            val error = (now as? FsResult.Err)?.let { provider.reasonFor(it.error, path) }
            when {
                provider.isLink(path) -> FileWriteResult.Failed(FsError.ReadOnly)
                error != null && error != FsError.NotFound -> FileWriteResult.Failed(error)
                version != null && now != FsResult.Ok(version) -> FileWriteResult.Changed
                else -> provider.put(path, bytes, replaced = (now as? FsResult.Ok)?.value)
            }
        }

    override suspend fun create(
        path: FsPath,
        bytes: ByteArray,
    ): FileWriteResult = claimed(path) { it.put(path, bytes, replaced = null) }

    override suspend fun settle(volume: VolumeId): Boolean =
        withContext(ioDispatcher) { settle { it.path.volume == volume } }

    /** Settles the saves that [which] picks. One whose file is in use, as by the save itself, is left for later. */
    private suspend fun settle(which: (PendingSave) -> Boolean): Boolean =
        journal
            .all()
            .filter(which)
            .map { settleClaimed(it) }
            .all { it }

    @Suppress("SwallowedException") // As in [claimed]: the save stays in the journal for the next time.
    private suspend fun settleClaimed(save: PendingSave): Boolean =
        try {
            claims.claim(save.path) { withContext(NonCancellable) { settling.settle(save) } } == true
        } catch (e: SQLiteException) {
            false
        }

    @Suppress("SwallowedException") // The queue could not read which files its jobs use, so the file may be in use.
    private suspend fun claimed(
        path: FsPath,
        block: suspend (FileSystemProvider) -> FileWriteResult,
    ): FileWriteResult =
        try {
            claims.claim(path) {
                withContext(NonCancellable + ioDispatcher) {
                    journal.all().filter { it.path == path.withoutRef() }.forEach { settling.settle(it) }
                    when (val provider = providerOf(path)) {
                        is FsResult.Ok -> block(provider.value)
                        is FsResult.Err -> FileWriteResult.Failed(provider.error)
                    }
                }
            } ?: FileWriteResult.InUse
        } catch (e: SQLiteException) {
            FileWriteResult.Failed(FsError.InternalStorageFull)
        }

    private suspend fun providerOf(path: FsPath): FsResult<FileSystemProvider> {
        volumes.awaitVolume(path.volume)
        return volumes.providerFor(path.volume)
    }

    /**
     * Writes [bytes] beside [path], then gives them its name, in the place of the original if there is one: the file
     * that is still [replaced] once the slow part is done.
     */
    private suspend fun FileSystemProvider.put(
        path: FsPath,
        bytes: ByteArray,
        replaced: FileVersion?,
    ): FileWriteResult {
        val save = PendingSave(UUID.randomUUID().toString().replace("-", ""), path.withoutRef(), bytes.version())
        if (!journal.add(save)) return FileWriteResult.Failed(FsError.InternalStorageFull)
        val ready =
            writeNew(save.temp, bytes)
                .andThen { versionOf(save.temp) }
                .andThen { if (it == save.wanted) FsResult.Ok(Unit) else FsResult.Err(FsError.Io("written badly")) }
                .andThen { if (replaced == null) FsResult.Ok(null) else versionOf(path) }
        val result =
            when {
                ready is FsResult.Err -> FileWriteResult.Failed(reasonFor(ready.error, path))
                ready != FsResult.Ok(replaced) -> FileWriteResult.Changed
                else -> moveInPlace(save, takesPlace = replaced != null)
            }
        settling.settle(save)
        return result
    }
}

/** A provider can report an error for a step that reached the disk, so what the file holds then decides. */
private suspend fun FileSystemProvider.moveInPlace(
    save: PendingSave,
    takesPlace: Boolean,
): FileWriteResult {
    val name = save.path.name.orEmpty()
    val moved =
        when {
            !takesPlace -> rename(save.temp, name)
            capabilities.replace -> replace(save.temp, save.path)
            else -> rename(save.path, save.backup.name.orEmpty()).andThen { rename(save.temp, name) }
        }
    val isThere = (moved is FsResult.Ok || takesPlace) && versionOf(save.path) == FsResult.Ok(save.wanted)
    syncFolder(save.path.parent())
    return when {
        isThere -> FileWriteResult.Written(save.wanted)
        moved is FsResult.Err -> FileWriteResult.Failed(reasonFor(moved.error, save.path))
        else -> FileWriteResult.Failed(FsError.Io("not in place"))
    }
}

private suspend fun FileSystemProvider.readKnown(
    path: FsPath,
    entry: Entry,
    maxBytes: Int,
    volumes: VolumeRepository,
): FsResult<StoredFile> =
    when {
        entry.kind != Entry.Kind.File -> {
            FsResult.Err(FsError.Unsupported)
        }

        (entry.size ?: 0) > maxBytes -> {
            FsResult.Err(FsError.FileTooLarge)
        }

        else -> {
            readAll(
                path,
                maxBytes,
                entry.size,
            ).andThen { FsResult.Ok(StoredFile(it, it.version(), isReadOnly(path, volumes))) }
        }
    }

/** A link counts too: the new file would take its place, not that of the file it leads to. */
private suspend fun FileSystemProvider.isReadOnly(
    path: FsPath,
    volumes: VolumeRepository,
): Boolean =
    path.archive != null || isLink(path) ||
        volumes.observeVolumes().first().any { it.id == path.volume && it.access != Volume.Access.Ready }

/** What [error] means for [path]: on a card that was pulled everything is `NotFound`, its root too. */
internal suspend fun FileSystemProvider.reasonFor(
    error: FsError,
    path: FsPath,
): FsError = if (error == FsError.NotFound && !reaches(path)) FsError.VolumeUnavailable else error

/** Whether the volume of [path] answers. */
internal suspend fun FileSystemProvider.reaches(path: FsPath): Boolean =
    stat(FsPath.root(path.volume, path.caseInsensitive, path.idAddressed)) is FsResult.Ok
