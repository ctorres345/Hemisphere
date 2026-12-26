package io.github.ctorres345.hemisphere.core.archive

import java.io.InputStream
import java.time.Instant

/**
 * A file or folder to put in a new archive as [path], its names from the top of the archive. [size] is the bytes a
 * file is expected to have, or `null` when nobody knows. [open] gives them; a folder has none.
 */
class NewEntry(
    val path: List<String>,
    val size: Long?,
    val modified: Instant?,
    val open: (() -> InputStream)?,
)
