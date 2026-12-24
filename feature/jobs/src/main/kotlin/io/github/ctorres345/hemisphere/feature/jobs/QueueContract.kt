package io.github.ctorres345.hemisphere.feature.jobs

import io.github.ctorres345.hemisphere.core.domain.jobs.ObservedJob
import io.github.ctorres345.hemisphere.core.model.ConflictChoice
import io.github.ctorres345.hemisphere.core.model.ConflictId
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.JobId

/**
 * What the progress chip and the queue sheet show.
 *
 * @param active the jobs that are queued, running, paused or waiting, oldest first.
 * @param finished the ones that ended, newest first, until the user clears them.
 * @param announced the last job that started, ended or came to need the user, for TalkBack to say.
 * @param loaded whether the queue was read once: the jobs it held by then are old, so they are not announced.
 * @param changeFailed whether the user's last change could not be saved.
 * @param chip null while no job is active and no failure is new to the user: the chip is hidden.
 * @param question the conflict on screen, over the queue sheet. It goes away once the job no longer asks it.
 * @param startOn the job whose question was opened last: the queue sheet starts on it when it shows again.
 * @param answered the last conflict that was answered. A list of jobs read before the answer still asks it.
 * @param following the job that was just answered: its next question opens by itself, until the user leaves
 * or changes the queue.
 * @param seenFailures the jobs whose failures the closed queue sheet showed. A list of jobs read before that was
 * saved still has them as new.
 */
data class QueueUiState(
    val active: List<ObservedJob> = emptyList(),
    val finished: List<ObservedJob> = emptyList(),
    val chip: ChipState? = null,
    val sheetOpen: Boolean = false,
    val changeFailed: Boolean = false,
    val announced: ObservedJob? = null,
    val loaded: Boolean = false,
    val question: ConflictQuestion? = null,
    val startOn: JobId? = null,
    val answered: ConflictId? = null,
    val following: JobId? = null,
    val seenFailures: Set<JobId> = emptySet(),
)

/**
 * The progress chip: how many jobs are active and how far they are together, null until that is known.
 * [waiting] is set while a job waits for the answer to a conflict. [failed] counts the jobs that failed, in
 * full or in part, since the user last closed the queue sheet, and [failure] is why, when they all have the same
 * known reason. [originalsKept] is set when all that went wrong is that moves could not delete originals: how many.
 */
data class ChipState(
    val jobs: Int,
    val percent: Int?,
    val waiting: Boolean = false,
    val failed: Int = 0,
    val originalsKept: Int = 0,
    val failure: FsError? = null,
)

/** Everything the user can do with the queue. */
sealed interface QueueIntent {
    /** The chip: the queue sheet, with the question of a job that waits for an answer over it. */
    data object Open : QueueIntent

    data object Close : QueueIntent

    data class Pause(
        val id: JobId,
    ) : QueueIntent

    data class Resume(
        val id: JobId,
    ) : QueueIntent

    /** The user says that the card now in is the one the job was using, and resumes it. */
    data class ConfirmCard(
        val id: JobId,
    ) : QueueIntent

    data class Cancel(
        val id: JobId,
    ) : QueueIntent

    data object ClearFinished : QueueIntent

    /** Shows what job [id] asks, or the queue sheet when it asks nothing any more. */
    data class ShowQuestion(
        val id: JobId,
    ) : QueueIntent

    /** Leaves the question open: its job goes on waiting. */
    data object AnswerLater : QueueIntent

    data class SetApplyToAll(
        val on: Boolean,
    ) : QueueIntent

    /** Answers [conflict] of job [id], and with [applyToAll] the job's later ones. */
    data class Answer(
        val id: JobId,
        val conflict: ConflictId,
        val choice: ConflictChoice,
        val applyToAll: Boolean,
    ) : QueueIntent
}

/** Everything that can change [QueueUiState]. */
sealed interface QueueResult {
    data class JobsLoaded(
        val jobs: List<ObservedJob>,
    ) : QueueResult

    /** The user's change of a job, or Clear, was saved or not. */
    data class ChangeEnded(
        val saved: Boolean,
    ) : QueueResult

    data object SheetOpened : QueueResult

    data object SheetClosed : QueueResult

    data class QuestionShown(
        val id: JobId,
    ) : QueueResult

    data object QuestionLeft : QueueResult

    data class ApplyToAllSet(
        val on: Boolean,
    ) : QueueResult

    /** The queue took the answer to [conflict]; not [taken] means that the job did not ask it any more. */
    data class Answered(
        val conflict: ConflictId,
        val taken: Boolean,
    ) : QueueResult
}
