package io.github.ctorres345.hemisphere.core.domain.files

import io.github.ctorres345.hemisphere.core.fs.VolumeRepository
import io.github.ctorres345.hemisphere.core.jobs.InternalEntries
import io.github.ctorres345.hemisphere.core.jobs.JobQueue
import io.github.ctorres345.hemisphere.core.model.EnqueueResult
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.JobId
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobRequest
import javax.inject.Inject

/**
 * Queues a new folder, or a new empty file, called [name] in [parent] (architecture §4 "New folder"). The name
 * is checked against the volume's limits, and a taken name is refused here, before the job is queued, so the
 * name dialog can show it; the provider's `AlreadyExists` is the backstop. The job's one root is the new entry,
 * so a copy into [parent] never blocks it.
 */
class CreateEntryUseCase
    @Inject
    constructor(
        private val jobs: JobQueue,
        private val volumes: VolumeRepository,
    ) {
        suspend operator fun invoke(
            parent: FsPath,
            name: String,
            kind: Entry.Kind,
        ): CreateEntryResult {
            val entry = parent.child(name)
            val refused = refusal(entry, name)
            return if (refused != null) CreateEntryResult.Failed(refused) else enqueue(entry, kind)
        }

        /** Why [entry] cannot be made: the volume cannot be read, [name] is refused, or it is taken. */
        private suspend fun refusal(
            entry: FsPath,
            name: String,
        ): FsError? {
            val limits = volumes.limitsFor(entry.volume)
            val provider = volumes.providerFor(entry.volume)
            return when {
                limits is FsResult.Err -> limits.error
                provider is FsResult.Err -> provider.error
                InternalEntries.checkName(name, (limits as FsResult.Ok).value) != null -> FsError.InvalidName
                (provider as FsResult.Ok).value.stat(entry) is FsResult.Ok -> FsError.AlreadyExists
                else -> null
            }
        }

        private suspend fun enqueue(
            entry: FsPath,
            kind: Entry.Kind,
        ): CreateEntryResult {
            val job =
                when (kind) {
                    Entry.Kind.Folder -> JobKind.CreateFolder
                    Entry.Kind.File -> JobKind.CreateFile
                }
            return when (val result = jobs.enqueue(JobRequest(job, listOf(entry)))) {
                is EnqueueResult.Accepted -> CreateEntryResult.Queued(result.id)
                EnqueueResult.InUse -> CreateEntryResult.InUse
            }
        }
    }

/** What [CreateEntryUseCase] did. */
sealed interface CreateEntryResult {
    data class Queued(
        val id: JobId,
    ) : CreateEntryResult

    /** A job that is not finished uses the entry or an ancestor of it ("In use by a job"). */
    data object InUse : CreateEntryResult

    /** Nothing was queued: `InvalidName`, `AlreadyExists`, or why the volume could not be read. */
    data class Failed(
        val error: FsError,
    ) : CreateEntryResult
}
