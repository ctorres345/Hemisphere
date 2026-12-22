package io.github.ctorres345.hemisphere.core.domain.trash

import io.github.ctorres345.hemisphere.core.jobs.JobQueue
import io.github.ctorres345.hemisphere.core.jobs.trash.TrashRepository
import io.github.ctorres345.hemisphere.core.jobs.trash.TrashRequests
import io.github.ctorres345.hemisphere.core.model.EnqueueResult
import io.github.ctorres345.hemisphere.core.model.JobId
import io.github.ctorres345.hemisphere.core.model.VolumeId
import kotlinx.coroutines.flow.first
import javax.inject.Inject

/**
 * Empties the Trash of one volume, or of every mounted one, for good: one job per volume, so a pulled card
 * holds back only its own. Only what is in Trash now goes. The caller asks the user first, as this cannot
 * be undone.
 */
class EmptyTrashUseCase
    @Inject
    constructor(
        private val trash: TrashRepository,
        private val jobs: JobQueue,
    ) {
        suspend operator fun invoke(volume: VolumeId? = null): EmptyTrashResult {
            val items = trash.observe().first().groupBy { it.place.volume }
            val chosen = items.filterKeys { volume == null || it == volume }
            val queued = mutableListOf<JobId>()
            val inUse = mutableListOf<VolumeId>()
            chosen.forEach { (id, onVolume) ->
                when (val result = jobs.enqueue(TrashRequests.empty(onVolume))) {
                    is EnqueueResult.Accepted -> queued += result.id
                    EnqueueResult.InUse -> inUse += id
                }
            }
            return if (chosen.isEmpty()) EmptyTrashResult.AlreadyEmpty else EmptyTrashResult.Queued(queued, inUse)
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
