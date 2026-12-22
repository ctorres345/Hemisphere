package io.github.ctorres345.hemisphere.core.domain.jobs

import io.github.ctorres345.hemisphere.core.jobs.JobQueue
import io.github.ctorres345.hemisphere.core.model.EnqueueResult
import io.github.ctorres345.hemisphere.core.model.JobId
import java.time.Duration
import java.time.Instant
import javax.inject.Inject

/**
 * Undoes a delete to Trash, move, rename or new folder (architecture §5 "Undo"), and gives back what a
 * Replace sent to Trash. Only the last such job can be undone, for [OFFERED_FOR] after it finished. One that
 * is not finished is cancelled first, and what it did so far is undone. The caller names the job it showed
 * Undo for, so a late tap never undoes another one, and a second tap finds it taken.
 */
class UndoLastUseCase internal constructor(
    private val jobs: JobQueue,
    private val now: () -> Instant,
) {
    @Inject
    constructor(jobs: JobQueue) : this(jobs, Instant::now)

    suspend operator fun invoke(job: JobId): UndoLastResult {
        val wasRunning = jobs.observe().value.any { it.id == job && !it.status.isFinished }
        if (!wasRunning && !isOffered(job)) return UndoLastResult.NotOffered
        return when (val reverse = jobs.undo(job)) {
            is EnqueueResult.Accepted -> UndoLastResult.Queued(reverse.id)
            EnqueueResult.InUse -> UndoLastResult.InUse
            null -> UndoLastResult.NotOffered
        }
    }

    private suspend fun isOffered(job: JobId): Boolean {
        val last = jobs.undoable()?.takeIf { it.id == job } ?: return false
        // A clock set back since then says nothing about how long ago it was.
        val age = Duration.between(last.finishedAt, now())
        return !age.isNegative && age < OFFERED_FOR
    }

    private companion object {
        val OFFERED_FOR: Duration = Duration.ofMinutes(10)
    }
}

/** What [UndoLastUseCase] did. */
sealed interface UndoLastResult {
    /** The job [id] undoes it now. It fails, and says why, when an entry was changed since. */
    data class Queued(
        val id: JobId,
    ) : UndoLastResult

    /** Another job uses one of the paths ("In use by a job"); Undo can be tried again. */
    data object InUse : UndoLastResult

    /**
     * Nothing to undo: another job came after it, the time is over, it was undone already, or it changed
     * nothing. A job that was still running is cancelled.
     */
    data object NotOffered : UndoLastResult
}
