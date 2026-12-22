package io.github.ctorres345.hemisphere.core.domain.trash

import io.github.ctorres345.hemisphere.core.jobs.InternalEntries
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.TrashItem
import io.github.ctorres345.hemisphere.core.model.VolumeId

/** Item [id] in [volume]'s Trash; without [knownOrigin] nobody knows where it was. */
internal fun trashItem(
    volume: String,
    id: String,
    knownOrigin: Boolean = true,
): TrashItem {
    val root = FsPath.root(VolumeId(volume))
    return TrashItem(
        place = root.child(InternalEntries.TRASH_FOLDER).child("files").child(id),
        name = "a.txt",
        kind = Entry.Kind.File,
        origin = root.child("a.txt").takeIf { knownOrigin },
    )
}
