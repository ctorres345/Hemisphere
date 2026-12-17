package io.github.ctorres345.hemisphere.core.jobs.trash

import java.io.ByteArrayOutputStream
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.temporal.ChronoUnit

/**
 * One `info/<id>.trashinfo` file (ADR 0007): the freedesktop.org Trash format. [path] is the
 * entry's place relative to the volume root, one segment per folder; [deletedAt] is local time,
 * to the second, as the spec writes it.
 */
internal data class TrashInfo(
    val path: List<String>,
    val deletedAt: LocalDateTime,
) {
    /** The file's text. Each segment is UTF-8 percent-encoded, so a newline in a name stays on one line. */
    fun text(): String =
        buildString {
            append(HEADER).append('\n')
            append("Path=").append(path.joinToString("/", transform = ::encode)).append('\n')
            append("DeletionDate=").append(DATE.format(deletedAt.truncatedTo(ChronoUnit.SECONDS))).append('\n')
            append("$VERSION_KEY=$VERSION").append('\n')
        }

    companion object {
        const val EXTENSION = ".trashinfo"
        private const val HEADER = "[Trash Info]"
        private const val VERSION_KEY = "X-Hemisphere-Version"
        private const val VERSION = "1"
        private val DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss")
        private const val UNRESERVED = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~"
        private const val HEX = "0123456789ABCDEF"
        private const val BYTE_MASK = 0xFF
        private const val NIBBLE = 4
        private const val LOW_NIBBLE = 0x0F
        private const val RADIX = 16
        private const val ESCAPE_LENGTH = 3
        private const val HEX_DIGITS = "0123456789ABCDEFabcdef"

        /**
         * The info in [text], or `null` when it is not one this app can read: another version, a
         * missing key or a broken escape. The scan leaves such a file alone.
         */
        fun parse(text: String): TrashInfo? {
            val lines = text.lines().map { it.trimEnd('\r') }
            val values =
                if (lines.firstOrNull() == HEADER) {
                    lines
                        .drop(1)
                        .mapNotNull { line -> line.split('=', limit = 2).takeIf { it.size == 2 } }
                        .associate { (key, value) -> key to value }
                } else {
                    emptyMap()
                }
            val segments = values["Path"]?.takeIf { it.isNotEmpty() }?.split('/')?.map(::decode)
            val path = segments?.filterNotNull()?.takeIf { it.size == segments.size && it.all(::isPlainName) }
            val date = values["DeletionDate"]?.let(::date)
            return if (values[VERSION_KEY] == VERSION && path != null && date != null) TrashInfo(path, date) else null
        }

        /** A card from elsewhere is untrusted: no empty, `.` or `..` segment, and no `/` or NUL in a name. */
        private fun isPlainName(segment: String): Boolean =
            segment.isNotEmpty() && segment != "." && segment != ".." && '/' !in segment && '\u0000' !in segment

        private fun date(text: String): LocalDateTime? =
            try {
                LocalDateTime.parse(text, DATE)
            } catch (
                @Suppress("SwallowedException") e: DateTimeParseException, // a bad date: not an info file we can read
            ) {
                null
            }

        private fun encode(segment: String): String =
            buildString {
                segment.toByteArray(Charsets.UTF_8).forEach { byte ->
                    val char = (byte.toInt() and BYTE_MASK).toChar()
                    if (char in UNRESERVED) {
                        append(char)
                    } else {
                        val value = byte.toInt() and BYTE_MASK
                        append('%').append(HEX[value shr NIBBLE]).append(HEX[value and LOW_NIBBLE])
                    }
                }
            }

        /** The segment with each `%XX` turned back into its byte, read as UTF-8; `null` for a broken escape. */
        private fun decode(segment: String): String? {
            val bytes = ByteArrayOutputStream()
            var at = 0
            var broken = false
            while (at < segment.length && !broken) {
                val escape = segment.indexOf('%', at).takeIf { it >= 0 } ?: segment.length
                bytes.write(segment.substring(at, escape).toByteArray(Charsets.UTF_8))
                if (escape < segment.length) {
                    val hex = segment.substring(escape + 1, minOf(escape + ESCAPE_LENGTH, segment.length))
                    val value = hex.takeIf { it.length == 2 && it.all { c -> c in HEX_DIGITS } }?.toInt(RADIX)
                    if (value == null) broken = true else bytes.write(value)
                }
                at = escape + ESCAPE_LENGTH
            }
            return if (broken) null else bytes.toString(Charsets.UTF_8.name())
        }
    }
}
