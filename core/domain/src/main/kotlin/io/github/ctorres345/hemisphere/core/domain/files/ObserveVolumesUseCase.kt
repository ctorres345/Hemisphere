package io.github.ctorres345.hemisphere.core.domain.files

import io.github.ctorres345.hemisphere.core.fs.VolumeRepository
import io.github.ctorres345.hemisphere.core.model.Volume
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject

/**
 * Streams the mounted volumes: internal storage, the app's own folder, and each SD card or USB
 * drive while it is mounted, including one that still needs a grant ([Volume.access]). Emits again
 * when one is added or removed. The caller moves a pane whose volume leaves the list to the home
 * folder ([GetHomeFolderUseCase]).
 *
 * At start the first list may lack a card that is slow to answer. With `settled` the first list waits for it:
 * for a caller that would take a missing card for a removed one.
 */
class ObserveVolumesUseCase
    @Inject
    constructor(
        private val volumes: VolumeRepository,
    ) {
        operator fun invoke(settled: Boolean = false): Flow<List<Volume>> =
            if (settled) volumes.observeSettledVolumes() else volumes.observeVolumes()
    }
