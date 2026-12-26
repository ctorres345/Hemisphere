package io.github.ctorres345.hemisphere.core.model

/** How the names of the app's own temporary files start. No listing shows them, and no user may give such a name. */
object TempNames {
    /** What is being written. */
    const val PART = ".hemisphere-part-"

    /** What is out of the way for a moment while it, or another, gets its name. */
    const val RENAME = ".hemisphere-rename-"
}
