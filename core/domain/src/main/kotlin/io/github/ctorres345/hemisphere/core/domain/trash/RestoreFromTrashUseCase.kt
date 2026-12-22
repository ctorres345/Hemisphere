package io.github.ctorres345.hemisphere.core.domain.trash

import io.github.ctorres345.hemisphere.core.jobs.JobQueue
import io.github.ctorres345.hemisphere.core.jobs.trash.TrashRequests
import io.github.ctorres345.hemisphere.core.model.EnqueueResult
import io.github.ctorres345.hemisphere.core.model.JobId
import io.github.ctorres345.hemisphere.core.model.TrashItem
import javax.inject.Inject

/**
 * Queues a job that puts the items back where they were (architecture §5 "Restore"). One item of unknown
 * origin refuses the whole restore, before anything is queued.
 */
class RestoreFromTrashUseCase
    @Inject
    constructor(
        private val jobs: JobQueue,
    ) {
        suspend operator fun invoke(items: List<TrashItem>): RestoreFromTrashResult =
            when {
                items.isEmpty() -> RestoreFromTrashResult.NothingSelected
                items.any { it.origin == null } -> RestoreFromTrashResult.UnknownOrigin
                else -> enqueue(items)
            }

        private suspend fun enqueue(items: List<TrashItem>): RestoreFromTrashResult =
            when (val result = jobs.enqueue(TrashRequests.restore(items))) {
                is EnqueueResult.Accepted -> RestoreFromTrashResult.Queued(result.id)
                EnqueueResult.InUse -> RestoreFromTrashResult.InUse
            }
    }

/** What [RestoreFromTrashUseCase] did. */
sealed interface RestoreFromTrashResult {
    data class Queued(
        val id: JobId,
    ) : RestoreFromTrashResult

    /** A job that is not finished uses one of the items ("In use by a job"). */
    data object InUse : RestoreFromTrashResult

    /** An item's info file is broken or not trusted, so nobody knows where it was. */
    data object UnknownOrigin : RestoreFromTrashResult

    data object NothingSelected : RestoreFromTrashResult
}
