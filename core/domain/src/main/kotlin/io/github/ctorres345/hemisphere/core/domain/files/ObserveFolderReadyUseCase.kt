package io.github.ctorres345.hemisphere.core.domain.files

import io.github.ctorres345.hemisphere.core.fs.VolumeRepository
import io.github.ctorres345.hemisphere.core.model.Volume
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import javax.inject.Inject

/**
 * Whether something picked through the system's folder picker can be browsed now: a folder granted
 * by hand, or a card or USB drive served through its root grant. Without all-files access, that is
 * what lets the app past the access screen; the home folder is then that volume.
 */
class ObserveFolderReadyUseCase
    @Inject
    constructor(
        private val volumes: VolumeRepository,
    ) {
        operator fun invoke(): Flow<Boolean> =
            volumes
                .observeVolumes()
                .map { list -> list.any { it.kind != Volume.Kind.Internal && it.access == Volume.Access.Ready } }
                .distinctUntilChanged()
    }
