package io.github.ctorres345.hemisphere.core.archive

import io.github.ctorres345.hemisphere.core.fs.FileSystemProvider
import io.github.ctorres345.hemisphere.core.fs.VolumeRepository
import io.github.ctorres345.hemisphere.core.model.ArchivePassword
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.model.VolumeLimits
import io.github.ctorres345.hemisphere.core.model.andThen
import io.github.ctorres345.hemisphere.core.model.archive
import io.github.ctorres345.hemisphere.core.model.storage

/**
 * [real], and the inside of any archive on them as a volume (architecture §3 "Looking inside an archive"). Such a
 * volume is there while that of its archive is. [observeVolumes] never lists one. Names that [refuses] says are not
 * shown, as they could not be copied out.
 */
class ArchiveVolumes(
    private val real: VolumeRepository,
    private val opener: ArchiveOpener,
    private val refuses: (String) -> Boolean,
) : VolumeRepository by real {
    /** The last ones used, so that going from folder to folder in an archive does not read its list each time. */
    private val browsed =
        object : LinkedHashMap<VolumeId, BrowsedArchive>(KEPT, LOAD, true) {
            override fun removeEldestEntry(eldest: Map.Entry<VolumeId, BrowsedArchive>) = size > KEPT
        }

    override fun providerFor(volume: VolumeId): FsResult<FileSystemProvider> {
        val archive = volume.archive ?: return real.providerFor(volume)
        return real.providerFor(archive.volume).andThen { FsResult.Ok(browsed(volume, archive, it)) }
    }

    override suspend fun unlock(
        archive: FsPath,
        password: ArchivePassword,
    ): FsResult<Unit> {
        real.awaitVolume(archive.volume)
        return real.providerFor(archive.volume).andThen { opener.unlock(it, archive, password) }
    }

    private fun browsed(
        volume: VolumeId,
        file: FsPath,
        storage: FileSystemProvider,
    ): BrowsedArchive =
        synchronized(browsed) {
            browsed[volume]?.takeIf { it.storage === storage }
                ?: BrowsedArchive(storage, file, opener, refuses).also { browsed[volume] = it }
        }

    override suspend fun awaitVolume(volume: VolumeId) = real.awaitVolume(volume.storage)

    override fun limitsFor(volume: VolumeId): FsResult<VolumeLimits> =
        if (volume.archive == null) real.limitsFor(volume) else FsResult.Ok(VolumeLimits.NONE)

    private companion object {
        /** Both panes, and the one each was in before. */
        const val KEPT = 4
        const val LOAD = 0.75f
    }
}
