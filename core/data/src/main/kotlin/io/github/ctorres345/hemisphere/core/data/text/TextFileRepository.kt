package io.github.ctorres345.hemisphere.core.data.text

import io.github.ctorres345.hemisphere.core.model.FileVersion
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.VolumeId

/** Reads and saves whole small files, for the text editor (architecture §3 "Text files"). */
interface TextFileRepository {
    /** The file at [path]. `FileTooLarge` above [maxBytes], `VolumeUnavailable` when its card is not in. */
    suspend fun read(
        path: FsPath,
        maxBytes: Int,
    ): FsResult<StoredFile>

    /**
     * Saves [bytes] as the file at [path]. They are written to a temporary file first, which then takes the
     * original's place, so a failure leaves the original as it was. When the file no longer holds [version] nothing
     * is written; null takes the place of whatever is there, or of nothing.
     */
    suspend fun write(
        path: FsPath,
        bytes: ByteArray,
        version: FileVersion?,
    ): FileWriteResult

    /** Saves [bytes] as a new file. `AlreadyExists` when the name is taken. */
    suspend fun create(
        path: FsPath,
        bytes: ByteArray,
    ): FileWriteResult

    /**
     * Cleans up after the saves on [volume] that a crash or a pulled card cut short, and puts an original back that was
     * out of the way. False when one is to be tried again.
     */
    suspend fun settle(volume: VolumeId): Boolean
}

/** A file's [bytes] as they were read. [readOnly] is whether the app cannot change it. */
class StoredFile(
    val bytes: ByteArray,
    val version: FileVersion,
    val readOnly: Boolean,
)

/** What came of a save. */
sealed interface FileWriteResult {
    /** The file now holds [version]. */
    data class Written(
        val version: FileVersion,
    ) : FileWriteResult

    /** Somebody changed the file since it was read, or removed it. */
    data object Changed : FileWriteResult

    /** A job that is not finished uses the file. */
    data object InUse : FileWriteResult

    data class Failed(
        val error: FsError,
    ) : FileWriteResult
}
