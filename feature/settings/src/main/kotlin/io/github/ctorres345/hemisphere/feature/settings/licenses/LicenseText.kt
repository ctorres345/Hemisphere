package io.github.ctorres345.hemisphere.feature.settings.licenses

/** A line at least this long was broken only to fit a page, so the next one goes on with it. */
private const val WRAPPED_LINE_LENGTH = 50

/** `* Redistributions of source code`, `(a) You must cause`. */
private val listItem = Regex("""([*-]|\([a-z]\))\s.*""")

/** Each copyright line stands alone, however long the line before or after it. */
private const val COPYRIGHT = "Copyright "

private val blankLines = Regex("\\n\\s*\\n")

/**
 * The paragraphs of a license text, without the line breaks that fit it to an 80-column page: they would
 * break every line a second time on a phone. Short lines, as in a title, and
 * list items stay on their own.
 */
internal fun licenseParagraphs(text: String): List<String> =
    text
        .split(blankLines)
        .map { paragraph ->
            val lines = paragraph.lines().map { it.trim() }.filter { it.isNotEmpty() }
            buildString {
                lines.forEachIndexed { index, line ->
                    if (index > 0) {
                        append(if (wraps(lines[index - 1], line)) ' ' else '\n')
                    }
                    append(line)
                }
            }
        }.filter { it.isNotEmpty() }

private fun wraps(
    line: String,
    next: String,
) = line.length >= WRAPPED_LINE_LENGTH &&
    !listItem.matches(next) &&
    !line.startsWith(COPYRIGHT) &&
    !next.startsWith(COPYRIGHT)
