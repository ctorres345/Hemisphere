package io.github.ctorres345.hemisphere.core.domain.files

import io.github.ctorres345.hemisphere.core.fs.VolumeRepository
import io.github.ctorres345.hemisphere.core.jobs.JobQueue
import io.github.ctorres345.hemisphere.core.jobs.trash.TrashSupport
import io.github.ctorres345.hemisphere.core.model.EnqueueResult
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.JobId
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobRequest
import io.github.ctorres345.hemisphere.core.model.Volume
import kotlinx.coroutines.flow.first
import javax.inject.Inject

/**
 * Deletes entries of one folder (architecture §6.2). They go to their volume's Trash. On a volume without Trash
 * nothing is queued: the answer is [DeleteEntriesResult.NeedsConfirmation], and the caller asks the user.
 *
 * With `confirmed` they are deleted for good, on any volume. Pass it only when the user said yes to that.
 */
class DeleteEntriesUseCase
    @Inject
    constructor(
        private val jobs: JobQueue,
        private val volumes: VolumeRepository,
        private val trash: TrashSupport,
    ) {
        suspend operator fun invoke(
            entries: List<FsPath>,
            confirmed: Boolean = false,
        ): DeleteEntriesResult {
            val first = entries.firstOrNull() ?: return DeleteEntriesResult.NothingSelected
            val volume = volumes.observeVolumes().first().firstOrNull { it.id == first.volume }
            val refused = volume.refusal()
            return when {
                refused != null -> DeleteEntriesResult.Failed(refused)
                confirmed -> enqueue(JobKind.Delete, entries)
                trash.hasTrash(first.volume) -> enqueue(JobKind.Trash, entries)
                else -> DeleteEntriesResult.NeedsConfirmation(volume.noTrashReason())
            }
        }

        /** Why nothing on this volume can be deleted now, so that a pulled card is not taken for one without Trash. */
        private fun Volume?.refusal(): FsError? =
            when (this?.access) {
                null -> FsError.VolumeUnavailable
                Volume.Access.Ready -> null
                Volume.Access.NeedsGrant -> FsError.AccessDenied
                Volume.Access.ReadOnly -> FsError.ReadOnly
            }

        private fun Volume?.noTrashReason(): NoTrashReason =
            if (this?.kind == Volume.Kind.GrantedFolder) NoTrashReason.GrantedFolder else NoTrashReason.Storage

        private suspend fun enqueue(
            kind: JobKind,
            entries: List<FsPath>,
        ): DeleteEntriesResult =
            when (val result = jobs.enqueue(JobRequest(kind, entries))) {
                is EnqueueResult.Accepted -> DeleteEntriesResult.Queued(result.id)
                EnqueueResult.InUse -> DeleteEntriesResult.InUse
            }
    }

/** What [DeleteEntriesUseCase] did. */
sealed interface DeleteEntriesResult {
    /** The job [id] moves the entries to Trash, or deletes them for good when that was confirmed. */
    data class Queued(
        val id: JobId,
    ) : DeleteEntriesResult

    /** Nothing was queued: there is no Trash here, so the user has to agree to a delete that cannot be undone. */
    data class NeedsConfirmation(
        val reason: NoTrashReason,
    ) : DeleteEntriesResult

    /** A job that is not finished uses one of the paths ("In use by a job"). */
    data object InUse : DeleteEntriesResult

    data object NothingSelected : DeleteEntriesResult

    /** Nothing was queued: the volume is gone, or the app cannot change it. */
    data class Failed(
        val error: FsError,
    ) : DeleteEntriesResult
}

/** Why a volume has no Trash (architecture §5 "Who decides"). */
enum class NoTrashReason {
    /** It is a folder granted by hand, not a whole volume. */
    GrantedFolder,

    /** The storage cannot move entries, or refused the Trash folder. */
    Storage,
}
