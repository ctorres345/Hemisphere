package io.github.ctorres345.hemisphere.core.jobs.trash

import io.github.ctorres345.hemisphere.core.jobs.InternalEntries
import io.github.ctorres345.hemisphere.core.model.VolumeLimits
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
        private const val LAST_YEAR = 9999
        private const val UNRESERVED = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~"
        private const val HEX = "0123456789ABCDEF"
        private const val BYTE_MASK = 0xFF
        private const val NIBBLE = 4
        private const val LOW_NIBBLE = 0x0F
        private const val RADIX = 16
        private const val ESCAPE_LENGTH = 3
        private const val HEX_DIGITS = "0123456789ABCDEFabcdef"

        /** What [text] says; a card from elsewhere may hold anything. */
        fun parse(text: String): InfoFile {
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
            val path = segments?.filterNotNull()?.takeIf { it.size == segments.size && it.all(::isTrusted) }
            val date = values["DeletionDate"]?.let(::date)
            val version = values[VERSION_KEY]
            return when {
                (version?.toIntOrNull() ?: 0) > VERSION.toInt() -> InfoFile.LaterVersion
                version == VERSION && path != null && date != null -> InfoFile.Known(TrashInfo(path, date))
                else -> InfoFile.UnknownOrigin(date)
            }
        }

        /**
         * No empty, `.` or `..` segment (an absolute path starts with an empty one), no `/` or NUL in a
         * name, and none of the app's own names, so nothing is put into the Trash folder or hidden.
         */
        private fun isTrusted(segment: String): Boolean = InternalEntries.checkName(segment, VolumeLimits.NONE) == null

        private fun date(text: String): LocalDateTime? =
            try {
                LocalDateTime.parse(text, DATE).takeIf { it.year in 1..LAST_YEAR }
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

/** What one info file says. */
internal sealed interface InfoFile {
    /** When the item was deleted; `null` when the file does not say in a way this app can read. */
    val deletedAt: LocalDateTime?

    data class Known(
        val info: TrashInfo,
    ) : InfoFile {
        override val deletedAt: LocalDateTime get() = info.deletedAt
    }

    /**
     * "Unknown origin": a broken file, or a path the app does not trust. The item can be deleted but never
     * restored.
     */
    data class UnknownOrigin(
        override val deletedAt: LocalDateTime?,
    ) : InfoFile

    /** Written by a later version of the app: left alone, since this one cannot tell what it means. */
    data object LaterVersion : InfoFile {
        override val deletedAt: LocalDateTime? get() = null
    }
}
