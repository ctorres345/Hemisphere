package io.github.ctorres345.hemisphere.core.domain.files

import io.github.ctorres345.hemisphere.core.fs.GrantRequest
import io.github.ctorres345.hemisphere.core.fs.GrantRequests
import javax.inject.Inject

/**
 * "Pick one folder instead": asks for the system tree picker. The folder the user picks becomes a
 * volume of its own, or extends one the app can already read (architecture §3); the volume list
 * ([ObserveVolumesUseCase]) shows it.
 */
class PickFolderUseCase
    @Inject
    constructor(
        private val requests: GrantRequests,
    ) {
        operator fun invoke() = requests.request(GrantRequest.PickFolder)
    }
