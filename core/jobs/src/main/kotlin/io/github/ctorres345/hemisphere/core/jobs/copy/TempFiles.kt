package io.github.ctorres345.hemisphere.core.jobs.copy

import io.github.ctorres345.hemisphere.core.fs.FileSystemProvider
import io.github.ctorres345.hemisphere.core.fs.VolumeRepository
import io.github.ctorres345.hemisphere.core.jobs.InternalEntries
import io.github.ctorres345.hemisphere.core.jobs.JobCursor
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.VolumeId

/**
 * Deletes a temp path read from a saved cursor only while its name is still a temp name. On an
 * id-addressed volume a rename keeps the ref, so a temp path saved before the rename into place
 * resolves to the finished file afterwards.
 */
internal suspend fun FileSystemProvider.deleteTemp(path: FsPath) {
    val entry = (stat(path) as? FsResult.Ok)?.value ?: return
    if (entry.name.startsWith(InternalEntries.COPY_TEMP_PREFIX)) delete(path)
}

/** Deletes the temp file a cancelled copy or move left, as its [cursor] saved it. */
internal suspend fun VolumeRepository.discardTemp(cursor: JobCursor) {
    val temp = cursor.tempPath ?: return
    // No wait for an unmounted volume: the mount sweep (HEM-50) cleans its temp files.
    (providerFor(temp.volume) as? FsResult.Ok)?.value?.deleteTemp(temp)
}

/** Waits for [volume] to be mounted (or a timeout), then its provider, as copy and move runners do. */
internal suspend fun VolumeRepository.awaitProvider(volume: VolumeId): FsResult<FileSystemProvider> {
    awaitVolume(volume)
    return providerFor(volume)
}

/** Copy and move streaming sizes: one read and write buffer, and the bytes between saved checkpoints. */
internal object CopyTuning {
    const val CHUNK_SIZE = 256 * 1024
    const val CHECKPOINT_BYTES = 8L * 1024 * 1024
}

/** The folder [name] in [parent], with the ref its provider knows it by; `null` when it is none. */
internal suspend fun FileSystemProvider.folderAt(
    parent: FsPath,
    name: String,
): FsPath? =
    (stat(parent.child(name)) as? FsResult.Ok)
        ?.value
        ?.takeIf { it.kind == Entry.Kind.Folder }
        ?.let { parent.child(it.name, it.ref) }
