package io.github.ctorres345.hemisphere.core.jobs.trash

import io.github.ctorres345.hemisphere.core.fs.FileSystemProvider
import io.github.ctorres345.hemisphere.core.fs.VolumeRepository
import io.github.ctorres345.hemisphere.core.jobs.InternalEntries
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.core.model.VolumeId
import kotlinx.coroutines.flow.first
import javax.inject.Inject

/** A volume's Trash folder and the provider that reaches it. */
internal class TrashFolder(
    val provider: FileSystemProvider,
    val root: FsPath,
) {
    val folder: FsPath = root.child(InternalEntries.TRASH_FOLDER)
    val files: FsPath = folder.child(FILES)
    val info: FsPath = folder.child(INFO)

    fun infoFile(id: String): FsPath = info.child(id + TrashInfo.EXTENSION)

    fun idFolder(id: String): FsPath = files.child(id)

    companion object {
        const val FILES = "files"
        const val INFO = "info"
        const val NO_MEDIA = ".nomedia"
    }
}

/**
 * Decides whether a volume has Trash (architecture §5 "Who decides"): its provider can `move`, it
 * is a whole volume (internal, a path volume or a SAF volume-root grant; never a folder granted by
 * hand), the app can change it, and the Trash folder can be made at its root. The folder (with
 * `files/`, `info/` and `.nomedia`) is made here, so on the first delete, never on mount: a card
 * that refuses it has no Trash, and its delete is permanent.
 */
class TrashSupport
    @Inject
    constructor(
        private val volumes: VolumeRepository,
    ) {
        /** `true` when [volume] has Trash; makes its Trash folder when it has none yet. */
        suspend fun hasTrash(volume: VolumeId): Boolean = folderFor(volume) != null

        /** The volume's Trash folder, made if missing; `null` when the volume has no Trash. */
        internal suspend fun folderFor(volume: VolumeId): TrashFolder? {
            val found = existingFor(volume) ?: return null
            return found.takeIf { it.provider.ensure(it) }
        }

        /** `true` when [volume] is a whole volume that is not writable yet, or whose provider is not reachable yet. */
        internal suspend fun mayHoldTrashLater(volume: VolumeId): Boolean {
            val described = volumes.observeVolumes().first().firstOrNull { it.id == volume }
            val waiting = described?.access != Volume.Access.Ready || volumes.providerFor(volume) !is FsResult.Ok
            return described != null && described.kind != Volume.Kind.GrantedFolder && described.capabilities.move &&
                waiting
        }

        /** The Trash folder's place on [volume] when the volume could have Trash; makes nothing. */
        internal suspend fun existingFor(volume: VolumeId): TrashFolder? {
            val described = volumes.observeVolumes().first().firstOrNull { it.id == volume }
            val provider = (volumes.providerFor(volume) as? FsResult.Ok)?.value
            return if (described != null && provider != null && canHoldTrash(described, provider)) {
                TrashFolder(
                    provider,
                    FsPath.root(volume, described.limits.caseInsensitive, provider.capabilities.idAddressed),
                )
            } else {
                null
            }
        }

        private fun canHoldTrash(
            volume: Volume,
            provider: FileSystemProvider,
        ): Boolean {
            val whole = volume.kind != Volume.Kind.GrantedFolder && volume.access == Volume.Access.Ready
            return whole && volume.capabilities.move && provider.capabilities.move
        }

        private suspend fun FileSystemProvider.ensure(trash: TrashFolder): Boolean =
            folder(trash.folder) && folder(trash.files) && folder(trash.info) &&
                noMedia(trash.folder.child(TrashFolder.NO_MEDIA))

        private suspend fun FileSystemProvider.folder(path: FsPath): Boolean =
            when (val made = createDirectory(path)) {
                is FsResult.Ok -> true
                is FsResult.Err -> made.error == FsError.AlreadyExists && isFolder(path)
            }

        private suspend fun FileSystemProvider.isFolder(path: FsPath): Boolean =
            (stat(path) as? FsResult.Ok)?.value?.kind == Entry.Kind.Folder

        private suspend fun FileSystemProvider.noMedia(path: FsPath): Boolean =
            when (val made = writeNew(path, ByteArray(0))) {
                is FsResult.Ok -> true
                is FsResult.Err -> made.error == FsError.AlreadyExists
            }
    }
