package io.github.ctorres345.hemisphere.core.jobs

import io.github.ctorres345.hemisphere.core.data.text.TextFileRepository
import io.github.ctorres345.hemisphere.core.model.VolumeId
import javax.inject.Inject

/** Settles, each time a volume mounts, the saves of the text editor that a crash or a pulled card cut short. */
internal class TextSaveRecovery
    @Inject
    constructor(
        private val files: TextFileRepository,
    ) : MountTask {
        override suspend fun onMount(volume: VolumeId): Boolean = files.settle(volume)
    }
