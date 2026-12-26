package io.github.ctorres345.hemisphere.core.domain.text

import io.github.ctorres345.hemisphere.core.model.LineEnding

/** The line ending all of [text] has, or that it has more than one kind. */
internal fun lineEndingOf(text: String): LineEnding {
    var crLf = 0
    var lf = 0
    var cr = 0
    text.forEachIndexed { index, char ->
        when {
            char == '\n' -> if (text.getOrNull(index - 1) == '\r') crLf++ else lf++
            char == '\r' && text.getOrNull(index + 1) != '\n' -> cr++
        }
    }
    return when {
        crLf == 0 && cr == 0 -> LineEnding.Lf
        lf == 0 && cr == 0 -> LineEnding.CrLf
        lf == 0 && crLf == 0 -> LineEnding.Cr
        else -> LineEnding.Mixed
    }
}

/**
 * This text with [ending] for every line, or as it is when that is `Mixed`. Pasted text can bring line endings of its
 * own, so all are made alike first.
 */
internal fun String.withLineEnding(ending: LineEnding): String {
    if (ending == LineEnding.Mixed) return this
    val plain = if ('\r' in this) replace("\r\n", "\n").replace('\r', '\n') else this
    return when (ending) {
        LineEnding.CrLf -> plain.replace("\n", "\r\n")
        LineEnding.Cr -> plain.replace('\n', '\r')
        else -> plain
    }
}
