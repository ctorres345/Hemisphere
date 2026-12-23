package io.github.ctorres345.hemisphere.feature.jobs

import io.github.ctorres345.hemisphere.core.domain.jobs.ObservedJob
import io.github.ctorres345.hemisphere.core.model.JobId

/**
 * What the progress chip and the queue sheet show.
 *
 * @param active the jobs that are queued, running, paused or waiting, oldest first.
 * @param finished the ones that ended, newest first, until the user clears them.
 * @param announced the last job that started, ended or came to need the user, for TalkBack to say.
 * @param loaded whether the queue was read once: the jobs it held by then are old, so they are not announced.
 * @param changeFailed whether the user's last change could not be saved.
 * @param chip null while no job is active: the chip is hidden.
 */
data class QueueUiState(
    val active: List<ObservedJob> = emptyList(),
    val finished: List<ObservedJob> = emptyList(),
    val chip: ChipState? = null,
    val sheetOpen: Boolean = false,
    val changeFailed: Boolean = false,
    val announced: ObservedJob? = null,
    val loaded: Boolean = false,
)

/** The progress chip: how many jobs are active and how far they are together, null until that is known. */
data class ChipState(
    val jobs: Int,
    val percent: Int?,
)

/** Everything the user can do with the queue. */
sealed interface QueueIntent {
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
}
