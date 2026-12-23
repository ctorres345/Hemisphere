package io.github.ctorres345.hemisphere.core.platform

import android.net.Uri
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult

/** Gives another app a way to read one file (architecture §3). Implemented in `core:fs`. */
interface ShareUriProvider {
    /**
     * A `content://` URI for the file at [path], to put straight in an `Intent` and nothing else: never
     * parsed, never stored. It gives no access by itself; the `Intent` grants it, for reading only.
     * `Unsupported` for a folder, `NotFound` for a missing file and `AccessDenied` for a file outside
     * the storage the app browses, such as the app's own private files.
     */
    suspend fun shareableUri(path: FsPath): FsResult<Uri>
}
