package io.github.ctorres345.hemisphere.core.jobs

import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.TempNames
import io.github.ctorres345.hemisphere.core.model.VolumeLimits

/**
 * The app's own entries on a volume: the Trash folder and the temp names that copy and rename use
 * (architecture §3). Listings hide them and the job walker skips them.
 */
object InternalEntries {
    const val TRASH_FOLDER = ".Trash-hemisphere"

    /** A copy's temp files: `.hemisphere-part-<job>-<n>`. */
    const val COPY_TEMP_PREFIX = TempNames.PART

    /** A case-only rename's temp name: `.hemisphere-rename-<job>`. */
    const val RENAME_TEMP_PREFIX = TempNames.RENAME
    private val tempPrefixes = listOf(COPY_TEMP_PREFIX, RENAME_TEMP_PREFIX)

    fun isInternal(name: String): Boolean = name == TRASH_FOLDER || tempPrefixes.any(name::startsWith)

    /**
     * `null` when the user may give an entry [name] on a volume with [limits], else
     * [FsError.InvalidName]: the volume refuses it, or it is one of the app's own names in any case
     * (on a case-insensitive volume `.TRASH-HEMISPHERE` is the Trash folder), which listings would
     * hide and the mount scan would treat as a leftover.
     */
    fun checkName(
        name: String,
        limits: VolumeLimits,
    ): FsError? = limits.check(name) ?: FsError.InvalidName.takeIf { isReserved(name) }

    /** Whether [name] is one of the app's own, in any case. */
    fun isReserved(name: String): Boolean =
        name.equals(TRASH_FOLDER, ignoreCase = true) || tempPrefixes.any { name.startsWith(it, ignoreCase = true) }
}
