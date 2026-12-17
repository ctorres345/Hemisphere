package io.github.ctorres345.hemisphere.core.domain.files

import io.github.ctorres345.hemisphere.core.jobs.JobQueue
import io.github.ctorres345.hemisphere.core.model.EnqueueResult
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.JobId
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobRequest
import io.github.ctorres345.hemisphere.core.model.isAtOrInside
import javax.inject.Inject

/**
 * Queues a copy of [sources] into the folder [destination] (architecture §4). A destination that is
 * a source or inside one is refused before anything is queued, since the copy would walk into
 * itself; so is an empty selection. Paths compare by `EntryKey`.
 */
class CopyEntriesUseCase
    @Inject
    constructor(
        private val jobs: JobQueue,
    ) {
        suspend operator fun invoke(
            sources: List<FsPath>,
            destination: FsPath,
        ): CopyEntriesResult =
            when {
                sources.isEmpty() -> CopyEntriesResult.NothingSelected
                sources.any { destination.isAtOrInside(it) } -> CopyEntriesResult.DestinationInsideSource
                else -> enqueue(JobRequest(JobKind.Copy, sources, destination))
            }

        private suspend fun enqueue(request: JobRequest): CopyEntriesResult =
            when (val result = jobs.enqueue(request)) {
                is EnqueueResult.Accepted -> CopyEntriesResult.Queued(result.id)
                EnqueueResult.InUse -> CopyEntriesResult.InUse
            }
    }

/** What [CopyEntriesUseCase] did. */
sealed interface CopyEntriesResult {
    data class Queued(
        val id: JobId,
    ) : CopyEntriesResult

    /** A job that is not finished uses one of the paths ("In use by a job"). */
    data object InUse : CopyEntriesResult

    /** The destination is one of the sources or inside one. */
    data object DestinationInsideSource : CopyEntriesResult

    data object NothingSelected : CopyEntriesResult
}
