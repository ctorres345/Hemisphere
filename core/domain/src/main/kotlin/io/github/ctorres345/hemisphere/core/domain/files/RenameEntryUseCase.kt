package io.github.ctorres345.hemisphere.core.domain.files

import io.github.ctorres345.hemisphere.core.fs.VolumeRepository
import io.github.ctorres345.hemisphere.core.jobs.InternalEntries
import io.github.ctorres345.hemisphere.core.jobs.JobQueue
import io.github.ctorres345.hemisphere.core.model.EnqueueResult
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.JobId
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobRequest
import javax.inject.Inject

/**
 * Queues a rename of [entry] to a new name in the same folder (architecture §4 "Rename"). The name
 * is checked against the volume's limits first, and refused if it is one of the app's own names.
 * The same name, character for character, queues nothing. A short job: it runs at once, also while
 * a long copy runs on the volume, unless a job uses an overlapping path ("In use by a job").
 */
class RenameEntryUseCase
    @Inject
    constructor(
        private val jobs: JobQueue,
        private val volumes: VolumeRepository,
    ) {
        suspend operator fun invoke(
            entry: FsPath,
            newName: String,
        ): RenameEntryResult {
            val limits =
                when (val found = volumes.limitsFor(entry.volume)) {
                    is FsResult.Ok -> found.value
                    is FsResult.Err -> return RenameEntryResult.Failed(found.error)
                }
            return when {
                entry.name == null -> RenameEntryResult.Failed(FsError.InvalidName)
                InternalEntries.checkName(newName, limits) != null -> RenameEntryResult.Failed(FsError.InvalidName)
                newName == entry.name -> RenameEntryResult.Unchanged
                else -> enqueue(JobRequest(JobKind.Rename, listOf(entry), newName = newName))
            }
        }

        private suspend fun enqueue(request: JobRequest): RenameEntryResult =
            when (val result = jobs.enqueue(request)) {
                is EnqueueResult.Accepted -> RenameEntryResult.Queued(result.id)
                EnqueueResult.InUse -> RenameEntryResult.InUse
            }
    }

/** What [RenameEntryUseCase] did. */
sealed interface RenameEntryResult {
    data class Queued(
        val id: JobId,
    ) : RenameEntryResult

    /** A job that is not finished uses the entry, its folder or the new name ("In use by a job"). */
    data object InUse : RenameEntryResult

    /** The new name is the old one; nothing was queued. */
    data object Unchanged : RenameEntryResult

    /** Nothing was queued: [error] is `InvalidName` for a refused name, or why the volume could not be read. */
    data class Failed(
        val error: FsError,
    ) : RenameEntryResult
}
