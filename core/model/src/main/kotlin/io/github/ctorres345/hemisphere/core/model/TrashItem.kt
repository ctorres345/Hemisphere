package io.github.ctorres345.hemisphere.core.model

import java.time.Instant

/**
 * One entry in a volume's Trash (architecture §5). [place] is the item's own folder there, which names
 * it: jobs that restore or delete it take that path. [name], [kind] and [size] are the entry's (no size
 * for a folder). [origin] is where it was; `null` means "Unknown origin": its info file is broken or
 * points somewhere the app does not trust, so it can only be deleted. [deletedAt] is `null` when the
 * info file does not say.
 */
data class TrashItem(
    val place: FsPath,
    val name: String,
    val kind: Entry.Kind,
    val size: Long? = null,
    val origin: FsPath? = null,
    val deletedAt: Instant? = null,
)
