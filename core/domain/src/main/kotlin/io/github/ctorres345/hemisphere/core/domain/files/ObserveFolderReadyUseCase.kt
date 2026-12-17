package io.github.ctorres345.hemisphere.core.domain.files

import io.github.ctorres345.hemisphere.core.fs.VolumeRepository
import io.github.ctorres345.hemisphere.core.model.Volume
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import javax.inject.Inject

/**
 * Whether a folder granted by hand can be browsed now. Without all-files access, that is what lets
 * the app past the access screen (HEM-41); the home folder is then that folder.
 */
class ObserveFolderReadyUseCase
    @Inject
    constructor(
        private val volumes: VolumeRepository,
    ) {
        operator fun invoke(): Flow<Boolean> =
            volumes
                .observeVolumes()
                .map { list -> list.any { it.kind == Volume.Kind.GrantedFolder && it.access == Volume.Access.Ready } }
                .distinctUntilChanged()
    }
