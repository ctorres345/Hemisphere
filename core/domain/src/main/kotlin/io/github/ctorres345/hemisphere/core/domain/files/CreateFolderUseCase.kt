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
import io.github.ctorres345.hemisphere.core.model.andThen
import javax.inject.Inject

/**
 * Queues a new folder [name] in [parent] (architecture §4 "New folder"). The name is checked against
 * the volume's limits, and a taken name is refused here, before the job is queued, so the name
 * dialog can show it; the provider's `AlreadyExists` is the backstop. The job's one root is the new
 * folder, so a copy into [parent] never blocks it.
 */
class CreateFolderUseCase
    @Inject
    constructor(
        private val jobs: JobQueue,
        private val volumes: VolumeRepository,
    ) {
        suspend operator fun invoke(
            parent: FsPath,
            name: String,
        ): CreateFolderResult {
            val checked =
                volumes.limitsFor(parent.volume).andThen { limits ->
                    InternalEntries.checkName(name, limits)?.let { FsResult.Err(it) } ?: FsResult.Ok(Unit)
                }
            if (checked is FsResult.Err) return CreateFolderResult.Failed(checked.error)
            val folder = parent.child(name)
            val taken =
                volumes.providerFor(parent.volume).andThen { provider -> provider.stat(folder) } is FsResult.Ok
            return if (taken) CreateFolderResult.Failed(FsError.AlreadyExists) else enqueue(folder)
        }

        private suspend fun enqueue(folder: FsPath): CreateFolderResult =
            when (val result = jobs.enqueue(JobRequest(JobKind.CreateFolder, listOf(folder)))) {
                is EnqueueResult.Accepted -> CreateFolderResult.Queued(result.id)
                EnqueueResult.InUse -> CreateFolderResult.InUse
            }
    }

/** What [CreateFolderUseCase] did. */
sealed interface CreateFolderResult {
    data class Queued(
        val id: JobId,
    ) : CreateFolderResult

    /** A job that is not finished uses the folder or an ancestor of it ("In use by a job"). */
    data object InUse : CreateFolderResult

    /** Nothing was queued: `InvalidName`, `AlreadyExists`, or why the volume could not be read. */
    data class Failed(
        val error: FsError,
    ) : CreateFolderResult
}
