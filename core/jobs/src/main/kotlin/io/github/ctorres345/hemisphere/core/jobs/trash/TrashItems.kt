package io.github.ctorres345.hemisphere.core.jobs.trash

import io.github.ctorres345.hemisphere.core.jobs.InternalEntries
import io.github.ctorres345.hemisphere.core.jobs.conflict.nameKey
import io.github.ctorres345.hemisphere.core.jobs.db.TrashDao
import io.github.ctorres345.hemisphere.core.jobs.db.TrashIndexEntity
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.VolumeLimits
import io.github.ctorres345.hemisphere.core.model.encode
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** The id of the item whose folder this is (`.Trash-hemisphere/files/<id>`), or `null` for any other path. */
internal fun FsPath.trashId(): String? =
    segments
        .takeIf { it.size == ID_FOLDER_DEPTH && it[0] == InternalEntries.TRASH_FOLDER && it[1] == TrashFolder.FILES }
        ?.last()
        ?.takeIf { it.isTrashId() }

private const val ID_FOLDER_DEPTH = 3

/**
 * The entry of an item's [held] ones that [info] is about. It kept its name when it was trashed, but a SAF
 * restore under a new name (Keep both) renames it here before it moves, and may die in between: so an only
 * entry is the item whatever its name.
 */
internal fun TrashFolder.entryOf(
    info: TrashInfo,
    held: List<Entry>,
): Entry? = held.firstOrNull { nameKey(it.name) == nameKey(info.path.last()) } ?: held.singleOrNull()

private fun TrashFolder.nameKey(name: String) = VolumeLimits.NONE.nameKey(root, name)

/**
 * The index row of item [id], from its info [file] and the entries its folder has [held]; `null` when there
 * is nothing to show. The original path is built from the volume root and the info file's names, never a
 * provider ref, so the job and the mount scan write the same row. An item that holds several entries, none
 * with the name in its info file, is of unknown origin too.
 */
internal fun TrashFolder.row(
    id: String,
    file: InfoFile,
    held: List<Entry>,
): TrashIndexEntity? {
    val info = (file as? InfoFile.Known)?.info
    val named = info?.let { entryOf(it, held) }
    val shown = (named ?: held.firstOrNull()).takeUnless { file is InfoFile.LaterVersion }
    return shown?.let { entry ->
        TrashIndexEntity(
            volumeId = root.volume.value,
            trashName = id,
            name = entry.name,
            kind = entry.kind.name,
            size = entry.size.takeIf { entry.kind == Entry.Kind.File },
            originalPath = info?.takeIf { named != null }?.let { root.descend(it.path).encode() },
            deletedAt = file.deletedAt?.toEpochMilli(),
        )
    }
}

/** The path [names] lead to from this folder. */
internal fun FsPath.descend(names: List<String>): FsPath = names.fold(this) { path, name -> path.child(name) }

private fun LocalDateTime.toEpochMilli(): Long =
    truncatedTo(ChronoUnit.SECONDS).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

/**
 * Deletes item [id] for good with its row in [index]: its folder, then its info file, so a stop in between
 * leaves nothing without an info file. The paths are built from the id, so nothing outside the Trash folder is
 * reached, and the provider's `delete` never follows a link. An item that is already gone counts as deleted,
 * but only when the Trash folder can be listed without it: a pulled card answers `NotFound` too.
 */
internal suspend fun TrashFolder.deleteForever(
    id: String,
    index: TrashDao,
): FsResult<Unit> {
    val deleted = provider.delete(idFolder(id))
    val result =
        when {
            deleted is FsResult.Ok -> deleted.also { deleteInfoOrLeaveItToScan(id) }
            deleted.isNotFound() && takeBack(id) -> FsResult.Ok(Unit)
            else -> deleted
        }
    if (result is FsResult.Ok) index.deleteOne(root.volume.value, id)
    return result
}

private suspend fun TrashFolder.deleteInfoOrLeaveItToScan(id: String) {
    provider.delete(infoFile(id))
}

/** Forgets item [id] once its folder holds nothing; `false` when it still does, or cannot be read. */
internal suspend fun TrashFolder.tidy(
    id: String,
    index: TrashDao,
): Boolean = takeBack(id).also { if (it) index.deleteOne(root.volume.value, id) }
