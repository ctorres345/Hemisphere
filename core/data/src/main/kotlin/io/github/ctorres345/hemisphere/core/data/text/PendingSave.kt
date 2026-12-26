package io.github.ctorres345.hemisphere.core.data.text

import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.TempNames
import io.github.ctorres345.hemisphere.core.model.decodeFsPath
import io.github.ctorres345.hemisphere.core.model.encode

/**
 * A save of [path] under way. The new text is in [temp]. Where a file cannot take the place of another in one step,
 * the original waits as [backup] until the new one has its name. Both names are the app's own, which it never lists.
 */
internal class PendingSave(
    val id: String,
    val path: FsPath,
) {
    val temp: FsPath get() = path.parent().child(TEMP_PREFIX + id)
    val backup: FsPath get() = path.parent().child(BACKUP_PREFIX + id)

    companion object {
        const val TEMP_PREFIX = TempNames.PART + "text-"
        const val BACKUP_PREFIX = TempNames.RENAME + "text-"
    }
}

/** The saves under way, kept in private files, so that one cut short can be settled later. */
internal class SaveJournal(
    private val files: PrivateFiles,
) {
    /** False when it could not be written: then the save must not start. */
    fun add(save: PendingSave): Boolean = files.write(save.id, save.path.encode().encodeToByteArray())

    fun remove(save: PendingSave) = files.delete(save.id)

    fun all(): List<PendingSave> =
        files.names().mapNotNull { id ->
            files.read(id)?.let { decodeFsPath(it.decodeToString()) as? FsResult.Ok }?.let { PendingSave(id, it.value) }
        }
}
