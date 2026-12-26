package io.github.ctorres345.hemisphere.core.fs

import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.ReceivedFile

/**
 * Reads the files that other apps send (architecture §3 "Received files"). Only a `content:` URI of another app is
 * read: a `file:` URI would be opened with this app's own access to storage, which the sender may not have, and this
 * app's own provider would hand out what it only lends to others.
 */
interface ReceivedFiles {
    /**
     * What the other app says about the file at [uri]. `Unsupported` for a URI that is not read, `NotLent` when the
     * other app does not let this one read it.
     */
    suspend fun describe(uri: String): FsResult<ReceivedFile>

    /** The file's content from its start, with the errors of [describe]. The caller closes the [Source]. */
    suspend fun open(uri: String): FsResult<Source>
}
