package io.github.ctorres345.hemisphere.feature.settings.licenses

/** A line at least this long was broken only to fit a page, so the next one goes on with it. */
private const val WRAPPED_LINE_LENGTH = 50

/** `* Redistributions of source code`, `(a) You must cause`. */
private val listItem = Regex("""([*-]|\([a-z]\))\s.*""")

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
                        val wrapped = lines[index - 1].length >= WRAPPED_LINE_LENGTH && !listItem.matches(line)
                        append(if (wrapped) ' ' else '\n')
                    }
                    append(line)
                }
            }
        }.filter { it.isNotEmpty() }
