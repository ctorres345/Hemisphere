package io.github.ctorres345.hemisphere.core.domain.files

import io.github.ctorres345.hemisphere.core.data.access.AccessChoiceRepository
import io.github.ctorres345.hemisphere.core.fs.VolumeRepository
import io.github.ctorres345.hemisphere.core.model.Volume
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import javax.inject.Inject

/** Whether the app can be used without storage access, on what it can read anyway. */
enum class LimitedBrowsing {
    /** Nothing can be read. */
    Unavailable,

    /** Something can be read, but the user has not chosen to go on with only that. */
    Offered,

    /** The user picked something that can be read now, or chose to go on without access. */
    Chosen,
}

/**
 * What the app can browse without storage access: a folder granted by hand, or a card or USB drive. Some
 * devices let every app read a card with no permission, so a card that can be read is not yet the user's
 * choice. It is one when the user picked it or a folder in it, or chose [BrowseWithoutAccessUseCase]. The
 * home folder is then there.
 */
class ObserveLimitedBrowsingUseCase
    @Inject
    constructor(
        private val volumes: VolumeRepository,
        private val choice: AccessChoiceRepository,
    ) {
        operator fun invoke(): Flow<LimitedBrowsing> =
            combine(
                volumes.observeSettledVolumes(),
                choice.browsesWithoutAccess,
            ) { list, goesOn ->
                val readable = list.filter { it.kind != Volume.Kind.Internal && it.access.browsable }
                when {
                    readable.isEmpty() -> LimitedBrowsing.Unavailable
                    goesOn || readable.any { it.pickedFolder != null } -> LimitedBrowsing.Chosen
                    else -> LimitedBrowsing.Offered
                }
            }.distinctUntilChanged()
    }
