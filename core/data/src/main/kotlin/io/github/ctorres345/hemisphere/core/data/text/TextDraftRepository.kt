package io.github.ctorres345.hemisphere.core.data.text

import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.TextDraft

/** Keeps the text that the user has not saved yet, one for each file, in the app's private storage. Never backed up. */
interface TextDraftRepository {
    /** The draft of the file at [path], or null when there is none, or none that can be read. */
    suspend fun get(path: FsPath): TextDraft?

    /** Keeps [draft] in place of an older one. False when it could not be written. */
    suspend fun save(
        path: FsPath,
        draft: TextDraft,
    ): Boolean

    suspend fun delete(path: FsPath)
}
