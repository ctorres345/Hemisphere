package io.github.ctorres345.hemisphere.core.domain.files

import io.github.ctorres345.hemisphere.core.fs.LockedFolders
import io.github.ctorres345.hemisphere.core.fs.VolumeRepository
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.archive
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException

/**
 * Whether Android keeps a folder private, and which of its children it keeps private (architecture §3).
 * On Android 11+ `Android/data` and `Android/obb` at a real storage root cannot be read, so the browser
 * shows them as locked rows and opens them on a short explanation instead of listing them. The root's
 * kind comes from [volumes]: inside a folder granted by hand those folders list normally.
 */
class GetFolderLockUseCase
    @Inject
    constructor(
        private val lockedFolders: LockedFolders,
        private val volumes: VolumeRepository,
    ) {
        suspend operator fun invoke(dir: FsPath): FolderLock {
            // The inside of an archive is no storage: a backup of `Android/data` can be looked at.
            if (dir.archive != null || !lockedFolders.mayLock(dir)) return FolderLock.NONE
            // A failed lookup leaves the root unknown, which locks: never list a real root by mistake.
            val root =
                runCatching {
                    volumes.awaitVolume(dir.volume)
                    volumes.observeVolumes().first()
                }.onFailure { if (it is CancellationException) throw it }
                    .getOrNull()
                    ?.firstOrNull { it.id == dir.volume }
            return FolderLock(
                locked = lockedFolders.isLocked(dir, root),
                lockedChildren = lockedFolders.lockedChildren(dir, root),
            )
        }
    }

/**
 * [locked]: the folder itself cannot be read. [lockedChildren]: the lower-case names of child folders
 * that cannot be read; compare a listed name with [isChildLocked].
 */
data class FolderLock(
    val locked: Boolean = false,
    val lockedChildren: Set<String> = emptySet(),
) {
    fun isChildLocked(name: String): Boolean = lockedChildren.isNotEmpty() && LockedFolders.fold(name) in lockedChildren

    companion object {
        val NONE = FolderLock()
    }
}
