package io.github.ctorres345.hemisphere.core.model

/** How the characters of a text file are saved as bytes. */
enum class TextEncoding {
    Utf8,
    Utf16Le,
    Utf16Be,

    /** ISO-8859-1. Any bytes can be read as it, so it is what a file of no other encoding opens as. */
    Latin1,
}

/** How the lines of a text file end. */
enum class LineEnding {
    /** `\n`, also for a file with one line. */
    Lf,

    /** `\r\n`, as Windows writes. */
    CrLf,

    /** `\r`, as very old Mac files have. */
    Cr,

    /** Not all lines end alike. The text keeps each `\r`, so only the lines that the user changes differ. */
    Mixed,
}

/** What a text file keeps when it is saved. [hasMark] is whether it starts with a byte order mark. */
data class TextFormat(
    val encoding: TextEncoding = TextEncoding.Utf8,
    val hasMark: Boolean = false,
    val lineEnding: LineEnding = LineEnding.Lf,
)

/** What a file held when it was read: the SHA-256 of its bytes. Another value says that somebody changed it. */
@JvmInline
value class FileVersion(
    val sha256: String,
)

/** Text the user changed and did not save, with the [format] and [version] of the file it was opened from. */
data class TextDraft(
    val text: String,
    val format: TextFormat,
    val version: FileVersion,
)
