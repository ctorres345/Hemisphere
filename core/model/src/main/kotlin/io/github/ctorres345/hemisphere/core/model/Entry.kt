package io.github.ctorres345.hemisphere.core.model

import java.time.Instant

/** One child of a folder. It does not repeat the full path: the caller knows the parent. */
data class Entry(
    val name: String,
    val kind: Kind,
    val size: Long? = null,
    val modified: Instant? = null,
    val ref: ProviderRef? = null,
) {
    enum class Kind { Folder, File }

    /** Whether [name] says that this entry is hidden ([isHiddenName]). */
    val isHidden: Boolean get() = isHiddenName(name)
}

/** An [entry] and the [folder] it is in, for a list of entries that come from several folders. */
data class LocatedEntry(
    val folder: FsPath,
    val entry: Entry,
) {
    val path: FsPath get() = folder.child(entry.name, entry.ref)
}

/** Whether an entry called [name] is hidden: its name starts with a dot, as in `.nomedia`. */
fun isHiddenName(name: String): Boolean = name.startsWith('.')

/**
 * How much of [name] comes before its extension: up to a file's last dot. A folder, a name with no dot and a name
 * whose only dot comes first have no extension, so it is all of the name.
 */
fun stemLength(
    name: String,
    kind: Entry.Kind,
): Int {
    val dot = if (kind == Entry.Kind.File) name.lastIndexOf('.') else -1
    return if (dot > 0) dot else name.length
}

/**
 * One emission of a folder listing: everything read so far, in the folder's saved [sort], plus whether
 * reading is done. [sort] is null while the saved sort is not known yet.
 *
 * [showsHidden] says whether hidden entries are among [entries], null while that is not known yet. When they
 * are not, [hiddenLeftOut] is how many were read. [view] is how the folder shows, null as for [sort].
 */
data class Listing(
    val entries: List<Entry>,
    val complete: Boolean,
    val error: FsError? = null,
    val sort: FolderSort? = null,
    val showsHidden: Boolean? = null,
    val hiddenLeftOut: Int = 0,
    val view: ViewMode? = null,
)
