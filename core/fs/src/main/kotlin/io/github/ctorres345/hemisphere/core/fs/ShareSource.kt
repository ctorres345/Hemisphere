package io.github.ctorres345.hemisphere.core.fs

import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import java.io.File

/** Where a file that another app will read really is. Never leaves `core:fs`. */
internal sealed interface ShareSource {
    /** A file the app reads by path. */
    data class LocalFile(
        val file: File,
    ) : ShareSource

    /** A document, by the `content://` URI its grant covers. */
    data class Document(
        val uri: String,
    ) : ShareSource
}

/**
 * A provider whose files other apps can be given. Kept out of [FileSystemProvider], which says nothing
 * about how a file is stored. A provider that wraps another must pass this on too.
 */
internal interface SharesFiles {
    /** The file at [path]: `NotFound` when it is missing, `Unsupported` for a folder. */
    suspend fun shareSource(path: FsPath): FsResult<ShareSource>
}

/** [SharesFiles.shareSource], or `Unsupported` from a provider that has nothing to give. */
internal suspend fun FileSystemProvider.shareSourceOf(path: FsPath): FsResult<ShareSource> =
    (this as? SharesFiles)?.shareSource(path) ?: FsResult.Err(FsError.Unsupported)
