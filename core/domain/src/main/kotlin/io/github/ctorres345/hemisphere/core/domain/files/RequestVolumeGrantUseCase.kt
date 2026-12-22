package io.github.ctorres345.hemisphere.core.domain.files

import io.github.ctorres345.hemisphere.core.fs.GrantRequest
import io.github.ctorres345.hemisphere.core.fs.GrantRequests
import io.github.ctorres345.hemisphere.core.model.Volume
import javax.inject.Inject

/**
 * "Grant access" on a volume: asks for the system picker, on the root of a card or USB drive
 * (architecture §3, "Volume-root grant"). A folder granted by hand whose permission is gone has no
 * root to ask for, so the user picks it again.
 */
class RequestVolumeGrantUseCase
    @Inject
    constructor(
        private val requests: GrantRequests,
    ) {
        operator fun invoke(volume: Volume) =
            requests.request(
                if (volume.kind.removable) GrantRequest.VolumeRoot(volume.id) else GrantRequest.PickFolder,
            )
    }
