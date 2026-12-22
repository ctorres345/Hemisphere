package io.github.ctorres345.hemisphere.core.domain.trash

import io.github.ctorres345.hemisphere.core.jobs.JobQueue
import io.github.ctorres345.hemisphere.core.jobs.trash.TrashRequests
import io.github.ctorres345.hemisphere.core.model.EnqueueResult
import io.github.ctorres345.hemisphere.core.model.JobId
import io.github.ctorres345.hemisphere.core.model.TrashItem
import javax.inject.Inject

/**
 * Queues a job that deletes Trash items for good, also those of unknown origin. The caller asks the user
 * first, as this cannot be undone.
 */
class DeleteFromTrashUseCase
    @Inject
    constructor(
        private val jobs: JobQueue,
    ) {
        suspend operator fun invoke(items: List<TrashItem>): DeleteFromTrashResult =
            when {
                items.isEmpty() -> DeleteFromTrashResult.NothingSelected
                else -> enqueue(items)
            }

        private suspend fun enqueue(items: List<TrashItem>): DeleteFromTrashResult =
            when (val result = jobs.enqueue(TrashRequests.delete(items))) {
                is EnqueueResult.Accepted -> DeleteFromTrashResult.Queued(result.id)
                EnqueueResult.InUse -> DeleteFromTrashResult.InUse
            }
    }

/** What [DeleteFromTrashUseCase] did. */
sealed interface DeleteFromTrashResult {
    data class Queued(
        val id: JobId,
    ) : DeleteFromTrashResult

    /** A job that is not finished uses one of the items ("In use by a job"). */
    data object InUse : DeleteFromTrashResult

    data object NothingSelected : DeleteFromTrashResult
}
