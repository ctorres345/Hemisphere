package io.github.ctorres345.hemisphere.core.domain.details

import io.github.ctorres345.hemisphere.core.model.FsError

/** The checksums a file is given, in the order they show. */
enum class ChecksumKind { Crc32, Md5, Sha1, Sha256 }

/** The checksums of one file, in lower-case hexadecimal. */
data class Checksums(
    val values: Map<ChecksumKind, String>,
) {
    /**
     * Whether [expected], as the user typed or pasted it, is one of these. Capitals and spaces make no difference.
     * Null when nothing was typed.
     */
    fun compareWith(expected: String): ChecksumMatch? {
        val wanted = expected.filterNot { it.isWhitespace() }.lowercase()
        val same = values.entries.firstOrNull { it.value == wanted }
        return when {
            wanted.isEmpty() -> null
            same != null -> ChecksumMatch.Same(same.key)
            else -> ChecksumMatch.Different
        }
    }
}

/** What came of comparing a checksum the user has with those of the file. */
sealed interface ChecksumMatch {
    /** It is the file's checksum of this [kind]. */
    data class Same(
        val kind: ChecksumKind,
    ) : ChecksumMatch

    /** It is none of the file's checksums. */
    data object Different : ChecksumMatch
}

/** How far the reading of a file for its checksums is, and how it ends. */
sealed interface ChecksumProgress {
    /** [read] of [total] bytes are read; [total] is null when the size is not known. */
    data class Reading(
        val read: Long,
        val total: Long?,
    ) : ChecksumProgress

    data class Done(
        val checksums: Checksums,
    ) : ChecksumProgress

    /** The file changed while it was read, so what was read is of no use. */
    data object Changed : ChecksumProgress

    data class Failed(
        val error: FsError,
    ) : ChecksumProgress
}
