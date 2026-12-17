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
 * Queues a move of [sources] into the folder [destination] (architecture §4). Refused before anything
 * is queued: an empty selection, a destination that is a source or inside one (a folder cannot move
 * into itself), and a source whose folder already is the destination (it would move onto its own
 * location). One refused source refuses the whole move. Paths compare by `EntryKey`.
 */
class MoveEntriesUseCase
    @Inject
    constructor(
        private val jobs: JobQueue,
    ) {
        suspend operator fun invoke(
            sources: List<FsPath>,
            destination: FsPath,
        ): MoveEntriesResult =
            when {
                sources.isEmpty() -> MoveEntriesResult.NothingSelected
                sources.any { destination.isAtOrInside(it) } -> MoveEntriesResult.DestinationInsideSource
                sources.any { it.isInFolder(destination) } -> MoveEntriesResult.AlreadyThere
                else -> enqueue(JobRequest(JobKind.Move, sources, destination))
            }

        private suspend fun enqueue(request: JobRequest): MoveEntriesResult =
            when (val result = jobs.enqueue(request)) {
                is EnqueueResult.Accepted -> MoveEntriesResult.Queued(result.id)
                EnqueueResult.InUse -> MoveEntriesResult.InUse
            }

        /** Whether this entry sits directly in [folder]. */
        private fun FsPath.isInFolder(folder: FsPath): Boolean {
            if (segments.isEmpty()) return false
            val parent = parent()
            return parent.isAtOrInside(folder) && folder.isAtOrInside(parent)
        }
    }

/** What [MoveEntriesUseCase] did. */
sealed interface MoveEntriesResult {
    data class Queued(
        val id: JobId,
    ) : MoveEntriesResult

    /** A job that is not finished uses one of the paths ("In use by a job"). */
    data object InUse : MoveEntriesResult

    /** The destination is one of the sources or inside one: a folder cannot move into itself. */
    data object DestinationInsideSource : MoveEntriesResult

    /** A source is already in the destination folder, so it would move onto its own location. */
    data object AlreadyThere : MoveEntriesResult

    data object NothingSelected : MoveEntriesResult
}
