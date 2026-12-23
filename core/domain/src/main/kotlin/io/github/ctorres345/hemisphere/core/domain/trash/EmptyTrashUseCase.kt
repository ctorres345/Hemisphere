package io.github.ctorres345.hemisphere.core.domain.trash

import io.github.ctorres345.hemisphere.core.jobs.JobQueue
import io.github.ctorres345.hemisphere.core.jobs.trash.TrashRequests
import io.github.ctorres345.hemisphere.core.model.EnqueueResult
import io.github.ctorres345.hemisphere.core.model.JobId
import io.github.ctorres345.hemisphere.core.model.TrashItem
import io.github.ctorres345.hemisphere.core.model.VolumeId
import javax.inject.Inject

/**
 * Empties Trash for good: one job per volume, so a pulled card holds back only its own. Only the items given
 * go, so that nothing trashed after the user was asked goes with them. The caller asks the user first, as
 * this cannot be undone.
 */
class EmptyTrashUseCase
    @Inject
    constructor(
        private val jobs: JobQueue,
    ) {
        suspend operator fun invoke(items: List<TrashItem>): EmptyTrashResult {
            val queued = mutableListOf<JobId>()
            val inUse = mutableListOf<VolumeId>()
            items.groupBy { it.place.volume }.forEach { (id, onVolume) ->
                when (val result = jobs.enqueue(TrashRequests.empty(onVolume))) {
                    is EnqueueResult.Accepted -> queued += result.id
                    EnqueueResult.InUse -> inUse += id
                }
            }
            return if (items.isEmpty()) EmptyTrashResult.AlreadyEmpty else EmptyTrashResult.Queued(queued, inUse)
        }
    }

/** What [EmptyTrashUseCase] did. */
sealed interface EmptyTrashResult {
    /** One job per volume. On the volumes [inUse] a job uses Trash ("In use by a job"), so theirs stays. */
    data class Queued(
        val ids: List<JobId>,
        val inUse: List<VolumeId> = emptyList(),
    ) : EmptyTrashResult

    data object AlreadyEmpty : EmptyTrashResult
}
