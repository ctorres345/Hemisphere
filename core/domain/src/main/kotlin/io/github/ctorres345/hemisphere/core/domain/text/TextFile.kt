package io.github.ctorres345.hemisphere.core.domain.text

import io.github.ctorres345.hemisphere.core.model.FileVersion
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.TextFormat

/** A file above this many bytes opens to be read only. */
const val MAX_EDIT_BYTES = 1024 * 1024

/** A file above this many bytes does not open. */
const val MAX_READ_BYTES = 10 * MAX_EDIT_BYTES

/** A file with a line above this many characters opens to be read only: Android lays out a whole line on each key. */
const val MAX_EDIT_LINE = 20_000

/** An open text file. It cannot be changed when [readOnly] says why; then [rows] are what to show it by. */
data class TextFile(
    val text: String,
    val format: TextFormat,
    val version: FileVersion,
    val readOnly: ReadOnlyReason? = null,
    val rows: TextRows? = null,
)

enum class ReadOnlyReason {
    /** Above [MAX_EDIT_BYTES]. */
    TooLarge,

    /** A line above [MAX_EDIT_LINE]. */
    LongLines,

    /** The app may not write where the file is. */
    Storage,
}

/** What came of opening a text file. */
sealed interface OpenTextResult {
    data class Opened(
        val file: TextFile,
    ) : OpenTextResult

    /** What the file holds is not text. */
    data object NotText : OpenTextResult

    /** `FileTooLarge` above [MAX_READ_BYTES]. */
    data class Failed(
        val error: FsError,
    ) : OpenTextResult
}

/** What came of saving a text file. */
sealed interface SaveTextResult {
    /** The file at [path] now holds the text. */
    data class Saved(
        val path: FsPath,
        val version: FileVersion,
    ) : SaveTextResult

    /** Somebody changed or removed the file since it was opened, so nothing was saved. */
    data object Changed : SaveTextResult

    /** A job that is not finished uses the file. */
    data object InUse : SaveTextResult

    /** The file's encoding does not have one of the characters, so nothing was saved. */
    data object CannotEncode : SaveTextResult

    data class Failed(
        val error: FsError,
    ) : SaveTextResult
}
