package io.github.ctorres345.hemisphere.core.model

/**
 * The password of an archive, as the user typed it. It is never saved, and [toString] does not tell it, so that no
 * log or crash report has it.
 */
class ArchivePassword(
    val text: String,
) {
    override fun toString(): String = "ArchivePassword"
}
