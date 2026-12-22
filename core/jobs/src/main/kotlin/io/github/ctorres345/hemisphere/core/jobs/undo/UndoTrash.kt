package io.github.ctorres345.hemisphere.core.jobs.undo

import io.github.ctorres345.hemisphere.core.jobs.VolumeLocks
import io.github.ctorres345.hemisphere.core.jobs.conflict.surelyGone
import io.github.ctorres345.hemisphere.core.jobs.db.TrashDao
import io.github.ctorres345.hemisphere.core.jobs.move.SourceMoves
import io.github.ctorres345.hemisphere.core.jobs.trash.TrashFolder
import io.github.ctorres345.hemisphere.core.jobs.trash.TrashMover
import io.github.ctorres345.hemisphere.core.jobs.trash.TrashSupport
import io.github.ctorres345.hemisphere.core.jobs.trash.randomId
import io.github.ctorres345.hemisphere.core.jobs.trash.tidy
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import java.time.LocalDateTime

/** What Undo does with a volume's Trash, each under the volume's job lock. */
internal class UndoTrash(
    private val locks: VolumeLocks,
    private val support: TrashSupport,
    private val index: TrashDao,
) {
    private val mover = TrashMover(index, LocalDateTime::now, ::randomId)

    /** Why [step] cannot run now, or `null`. */
    suspend fun problemWith(step: UndoStep.Restore): UndoProblem? {
        val trash = support.existingFor(step.path.volume)
        return if (trash == null) UndoProblem(FsError.VolumeUnavailable) else trash.problemWith(step)
    }

    /** Brings the entry back; with [isResumed] an earlier run may have done it already. */
    suspend fun restore(
        step: UndoStep.Restore,
        isResumed: Boolean,
    ): UndoProblem? =
        locks.withVolumes(setOf(step.path.volume)) {
            val trash = support.existingFor(step.path.volume)
            if (trash == null) UndoProblem(FsError.VolumeUnavailable) else trash.restore(step, isResumed)
        }

    private suspend fun TrashFolder.restore(
        step: UndoStep.Restore,
        isResumed: Boolean,
    ): UndoProblem? {
        val held = heldBy(step)
        val isBack = isResumed && provider.surelyGone(held, files) && provider.stat(step.path) is FsResult.Ok
        val problem =
            if (isBack) {
                null
            } else {
                problemWith(step.copy(isNameFreed = false))
                    ?: provider.problemMaking(step.path.parent())
                    ?: SourceMoves(provider).moveWhole(provider, held, step.path).problem()
            }
        if (problem == null) tidy(step.trashId, index)
        return problem
    }

    /**
     * Sends [path] to Trash. [earlier] is the id an earlier run claimed for it, and [claim] saves a new one.
     * [FsError.Unsupported] on a volume without Trash.
     */
    suspend fun setAside(
        path: FsPath,
        earlier: String?,
        claim: suspend (String) -> Unit,
    ): UndoProblem? {
        val trash = support.folderFor(path.volume) ?: return UndoProblem(FsError.Unsupported)
        return locks.withVolumes(setOf(path.volume)) {
            (earlier?.let { mover.settle(trash, it, path) } ?: mover.trash(trash, path, claim)).problem()
        }
    }

    /** Finishes or takes back what a stopped [setAside] of [path] made under [claim]. */
    suspend fun settle(
        path: FsPath,
        claim: String,
    ) {
        val trash = support.existingFor(path.volume) ?: return
        locks.withVolumes(setOf(path.volume)) { mover.settle(trash, claim, path) }
    }

    private suspend fun TrashFolder.problemWith(step: UndoStep.Restore): UndoProblem? =
        when (val held = provider.stat(heldBy(step))) {
            is FsResult.Ok -> {
                when {
                    provider.isLink(idFolder(step.trashId)) -> UndoProblem(UndoProblem.NOT_IN_TRASH)
                    step.isNameFreed -> null
                    else -> provider.problemTaking(step.path)
                }
            }

            is FsResult.Err -> {
                val isGone = held.error == FsError.NotFound
                if (isGone) UndoProblem(UndoProblem.NOT_IN_TRASH, held.error) else UndoProblem(held.error)
            }
        }

    private fun TrashFolder.heldBy(step: UndoStep.Restore): FsPath =
        idFolder(step.trashId).child(step.path.name.orEmpty())
}

/** Why this change did not happen; a taken name says so in the user's words. */
internal fun FsResult<*>.problem(): UndoProblem? =
    when (val error = (this as? FsResult.Err)?.error) {
        null -> null
        FsError.AlreadyExists -> UndoProblem(UndoProblem.TAKEN)
        else -> UndoProblem(error)
    }
