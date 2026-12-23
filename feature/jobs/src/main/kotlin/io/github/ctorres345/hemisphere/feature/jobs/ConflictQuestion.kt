package io.github.ctorres345.hemisphere.feature.jobs

import io.github.ctorres345.hemisphere.core.domain.jobs.ObservedJob
import io.github.ctorres345.hemisphere.core.model.ConflictChoice
import io.github.ctorres345.hemisphere.core.model.JobConflict
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobState
import io.github.ctorres345.hemisphere.core.model.JobStatus
import io.github.ctorres345.hemisphere.core.model.isSamePlaceAs
import java.time.Duration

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

/** How the incoming entry differs from the one that is there, in the order the sheet says it. */
internal enum class Difference { Newer, Older, Larger }

internal fun ConflictQuestion.differences(): List<Difference> {
    val incoming = conflict.details.incoming
    val existing = conflict.details.existing ?: return emptyList()
    val newSize = incoming.size
    val oldSize = existing.size
    return listOfNotNull(
        age(incoming.modified?.let { new -> existing.modified?.let { old -> Duration.between(old, new) } }),
        Difference.Larger.takeIf { newSize != null && oldSize != null && newSize > oldSize },
    )
}

/** FAT cards save times in steps of 2 seconds, so a copy of a file can look that much older than the file. */
private fun age(later: Duration?): Difference? =
    when {
        later == null || later.abs() < FAT_TIME_STEP -> null
        later.isNegative -> Difference.Older
        else -> Difference.Newer
    }

private val FAT_TIME_STEP: Duration = Duration.ofSeconds(2)
