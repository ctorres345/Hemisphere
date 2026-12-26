package io.github.ctorres345.hemisphere.core.fs

import io.github.ctorres345.hemisphere.core.model.FileFacts
import io.github.ctorres345.hemisphere.core.model.LocatedEntry

/** Looks inside a picture, a video or an APK for what its name and size do not tell. */
fun interface FileFactsReader {
    /** Null for a file of another type, and for one that Android cannot read. */
    suspend fun read(file: LocatedEntry): FileFacts?
}
