package io.github.ctorres345.hemisphere.core.fs

import io.github.ctorres345.hemisphere.core.model.ArchivePassword
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.model.VolumeLimits
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import javax.inject.Qualifier

/** The volumes that are real storage: the [VolumeRepository] without qualifier has more (architecture §3). */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class RealVolumes

/**
 * The volumes the app can reach and the one provider that owns each (architecture §3).
 */
interface VolumeRepository {
    /** The folder the app opens on: the root of the internal storage, [PrimaryVolume]. */
    fun homeFolder(): FsPath

    /**
     * The provider that owns [volume], or [io.github.ctorres345.hemisphere.core.model.FsError.VolumeUnavailable],
     * also for a folder granted by hand whose card is out. `AccessDenied` for a volume that needs a grant.
     */
    fun providerFor(volume: VolumeId): FsResult<FileSystemProvider>

    /**
     * Opens the locked archive at [archive] with [password], for as long as the app runs: `PasswordNeeded` then no
     * longer comes from what reads it. It does come from here when the password is wrong.
     */
    suspend fun unlock(
        archive: FsPath,
        password: ArchivePassword,
    ): FsResult<Unit> = FsResult.Err(FsError.Unsupported)

    /**
     * The volumes reachable now. Emits the current list on collect, then again when one mounts or goes away.
     * Right after a cold start the first list may hold internal storage only: a busy card takes seconds to
     * answer. A caller that takes a missing card for a removed one uses [observeSettledVolumes].
     */
    fun observeVolumes(): Flow<List<Volume>>

    /**
     * Returns once [volume] can be looked up: at once for internal storage, and for a removable
     * volume once the volumes mounted at start are known, so [providerFor] right after a cold start
     * does not call a mounted SD card unavailable. Call it before [providerFor] from a coroutine.
     */
    suspend fun awaitVolume(volume: VolumeId) = Unit

    /** [observeVolumes] from the first list that holds the removable volumes mounted at start. */
    fun observeSettledVolumes(): Flow<List<Volume>> =
        flow {
            awaitRemovableVolumes()
            emitAll(observeVolumes())
        }

    /** Returns once the removable volumes mounted at start are known: one [observeVolumes] leaves out is then out. */
    suspend fun awaitRemovableVolumes() = Unit

    /** What [volume]'s file system refuses, or `VolumeUnavailable` when it is not mounted. */
    fun limitsFor(volume: VolumeId): FsResult<VolumeLimits>
}
