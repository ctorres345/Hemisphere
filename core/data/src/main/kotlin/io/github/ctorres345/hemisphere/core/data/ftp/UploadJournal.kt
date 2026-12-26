package io.github.ctorres345.hemisphere.core.data.ftp

import io.github.ctorres345.hemisphere.core.model.FsPath

/**
 * An upload that has not ended: its bytes go to [temp], next to [target], the name it takes when complete.
 * While it replaces a file, that file waits under [replaced].
 */
data class PendingUpload(
    val temp: FsPath,
    val target: FsPath,
) {
    val replaced: FsPath get() = temp.parent().child(temp.name.orEmpty() + REPLACED_SUFFIX)

    private companion object {
        const val REPLACED_SUFFIX = "-old"
    }
}

/**
 * The uploads that have not ended, saved before their first byte is written. When the app is killed in one, this is
 * the only record of its hidden files, so the next start can tidy up.
 */
interface UploadJournal {
    suspend fun pending(): Set<PendingUpload>

    /** Throws [java.io.IOException] when it cannot be saved: then do not start the upload. */
    suspend fun add(upload: PendingUpload)

    suspend fun remove(upload: PendingUpload)
}
