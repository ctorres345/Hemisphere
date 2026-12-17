package io.github.ctorres345.hemisphere.core.jobs.copy

import io.github.ctorres345.hemisphere.core.fs.FileSystemProvider
import io.github.ctorres345.hemisphere.core.jobs.InternalEntries
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult

/**
 * Deletes a temp path read from a saved cursor only while its name is still a temp name. On an
 * id-addressed volume a rename keeps the ref, so a temp path saved before the rename into place
 * resolves to the finished file afterwards.
 */
internal suspend fun FileSystemProvider.deleteTemp(path: FsPath) {
    val entry = (stat(path) as? FsResult.Ok)?.value ?: return
    if (entry.name.startsWith(InternalEntries.COPY_TEMP_PREFIX)) delete(path)
}
