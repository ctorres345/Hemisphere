package io.github.ctorres345.hemisphere.core.model

/** A folder the user keeps in Places, shown there as [name]. [folder] is found by its name alone, so it has no ref. */
data class Bookmark(
    val id: Long,
    val folder: FsPath,
    val name: String,
)
