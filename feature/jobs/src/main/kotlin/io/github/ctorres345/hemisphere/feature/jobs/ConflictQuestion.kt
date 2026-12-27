package io.github.ctorres345.hemisphere.feature.jobs

import io.github.ctorres345.hemisphere.core.domain.jobs.ObservedJob
import io.github.ctorres345.hemisphere.core.model.ConflictChoice
import io.github.ctorres345.hemisphere.core.model.JobConflict
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobState
import io.github.ctorres345.hemisphere.core.model.JobStatus
import io.github.ctorres345.hemisphere.core.model.isSamePlaceAs

/** The conflict sheet: what [job] asks, and whether the answer is for its later conflicts too. */
data class ConflictQuestion(
    val job: JobState,
    val conflict: JobConflict,
    val applyToAll: Boolean = false,
) {
    /** Whether the job has other entries that may meet a taken name. A job of one entry has none. */
    val mayAskAgain: Boolean
        get() {
            val root = job.roots.singleOrNull() ?: return true
            // The root of a restore is the item's own folder in Trash, and the item is restored whole.
            return job.kind != JobKind.Restore && !root.isSamePlaceAs(conflict.details.source)
        }
}

/** What the user has to answer for this job to go on, or null. */
internal fun ObservedJob.question(): ConflictQuestion? =
    state.conflict
        ?.takeIf { state.status == JobStatus.WaitingForConflict }
        ?.let { ConflictQuestion(state, it) }

/** The intent of the button for [choice]. */
internal fun ConflictQuestion.answer(choice: ConflictChoice) =
    QueueIntent.Answer(job.id, conflict.id, choice, applyToAll = applyToAll && mayAskAgain)
