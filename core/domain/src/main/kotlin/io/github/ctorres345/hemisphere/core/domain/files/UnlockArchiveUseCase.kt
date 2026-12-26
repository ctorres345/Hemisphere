package io.github.ctorres345.hemisphere.core.domain.files

import io.github.ctorres345.hemisphere.core.fs.VolumeRepository
import io.github.ctorres345.hemisphere.core.model.ArchivePassword
import io.github.ctorres345.hemisphere.core.model.ArchiveType
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.andThen
import io.github.ctorres345.hemisphere.core.model.insideArchive
import io.github.ctorres345.hemisphere.core.model.opensWithPassword
import javax.inject.Inject

/**
 * Opens a locked archive with its password (architecture §3 "Passwords"). From then on it opens everywhere in the app,
 * until that is closed; the password is never saved. A wrong one is `PasswordNeeded`.
 */
class UnlockArchiveUseCase
    @Inject
    constructor(
        private val volumes: VolumeRepository,
    ) {
        suspend operator fun invoke(
            archive: FsPath,
            password: ArchivePassword,
        ): FsResult<Unit> = volumes.unlock(archive, password)
    }

/**
 * Whether [archive] waits for its password. Any other problem is not told here. Only a type that has a list is asked:
 * a packed tar would be read as a whole.
 */
internal suspend fun VolumeRepository.isLocked(archive: FsPath): Boolean {
    if (ArchiveType.of(archive.name.orEmpty())?.opensWithPassword != true) return false
    val inside = archive.insideArchive()
    awaitVolume(inside.volume)
    val top = providerFor(inside.volume).andThen { it.stat(inside) }
    return top is FsResult.Err && top.error == FsError.PasswordNeeded
}
