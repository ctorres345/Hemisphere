package io.github.ctorres345.hemisphere

import io.github.ctorres345.hemisphere.core.domain.files.ObserveStorageAccessUseCase
import io.github.ctorres345.hemisphere.core.domain.files.ObserveVolumesUseCase
import io.github.ctorres345.hemisphere.core.fs.GrantRequest
import io.github.ctorres345.hemisphere.core.fs.GrantRequests
import io.github.ctorres345.hemisphere.core.model.StorageAccessState
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.core.model.VolumeId
import kotlinx.coroutines.flow.combine
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Asks for the root of each SD card or USB drive that mounts without a grant (architecture §3,
 * "Volume-root grant"): once per mount and app run, and only while storage access is granted, so the
 * access screen never shows a picker for a card. A volume stays asked while it still needs a grant,
 * so backing out of the picker does not bring it back; it is asked again after it is removed and
 * mounted again, or after its grant is revoked (it was ready, then needs a grant again).
 */
@Singleton
class RootGrantPrompts
    @Inject
    constructor(
        private val observeVolumes: ObserveVolumesUseCase,
        private val observeAccess: ObserveStorageAccessUseCase,
        private val requests: GrantRequests,
    ) {
        private val asked = mutableSetOf<VolumeId>()

        /** Runs while the Activity is started; ends only when cancelled. */
        suspend fun run() {
            combine(observeVolumes(), observeAccess()) { volumes, access -> volumes to access }
                .collect { (volumes, access) -> onChange(volumes, access) }
        }

        private fun onChange(
            volumes: List<Volume>,
            access: StorageAccessState,
        ) {
            val waiting =
                volumes
                    .filter {
                        it.access == Volume.Access.NeedsGrant &&
                            (it.kind == Volume.Kind.SdCard || it.kind == Volume.Kind.Usb)
                    }.map { it.id }
            synchronized(asked) {
                asked.retainAll(waiting.toSet())
                if (access != StorageAccessState.Granted) return
                waiting.filter { asked.add(it) }.forEach { requests.request(GrantRequest.VolumeRoot(it)) }
            }
        }
    }
