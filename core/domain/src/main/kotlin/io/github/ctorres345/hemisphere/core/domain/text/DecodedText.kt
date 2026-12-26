package io.github.ctorres345.hemisphere.core.domain.text

import io.github.ctorres345.hemisphere.core.model.TextFormat

/** A file's text with `\n` for every line ending, unless they are mixed, and what it needs to become bytes again. */
internal data class DecodedText(
    val text: String,
    val format: TextFormat,
)
