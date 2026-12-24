package io.github.ctorres345.hemisphere.feature.trash

import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.Settings
import io.github.ctorres345.hemisphere.core.model.TrashItem
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.core.model.VolumeId
import java.time.Instant

/** Two volumes with items of every kind: files, a folder, one from a volume's root, one of unknown origin. */
internal object TrashSamples {
    val internal = Volume(VolumeId("primary"), "Internal storage", Volume.Kind.Internal)
    val sdCard = Volume(VolumeId("sd"), "SD card", Volume.Kind.SdCard)

    val zip = item(internal, "a1", "Download/ROMs/Legend of the Twin Hemispheres (USA).zip", size = 734_003_200)
    val notes = item(internal, "a2", "notes.txt", size = 2_048)
    val folder = item(internal, "a3", "Games/GBA").copy(kind = Entry.Kind.Folder)
    val iso = item(sdCard, "b1", "PSP/ISO/Moonlit Harbor (Japan) (En).iso", size = 524_288_000)
    val lost = item(sdCard, "b2", "save.bin", size = 131_072).copy(origin = null, deletedAt = null)

    val volumes = listOf(internal, sdCard)

    /** As the repository lists them: last deleted first, volumes mixed. */
    val items = listOf(iso, zip, notes, folder, lost)

    val listed = TrashResult.Listed(items, volumes)

    /** The screen once the settings are read, before Trash is. */
    val unread = TrashUiState(settings = Settings.DEFAULT)

    /** The screen once Trash is read, with [selected] pressed one by one. */
    fun state(vararg selected: TrashItem): TrashUiState =
        selected.fold(reduce(unread, listed)) { state, item -> reduce(state, TrashResult.Toggled(item.key)) }

    private fun item(
        volume: Volume,
        id: String,
        path: String,
        size: Long? = null,
    ): TrashItem {
        val root = FsPath.root(volume.id)
        val names = path.split('/')
        return TrashItem(
            place = root.child(".Trash-hemisphere").child("files").child(id),
            name = names.last(),
            kind = Entry.Kind.File,
            size = size,
            origin = names.fold(root) { folder, name -> folder.child(name) },
            deletedAt = Instant.parse("2026-11-02T12:00:00Z"),
        )
    }
}
