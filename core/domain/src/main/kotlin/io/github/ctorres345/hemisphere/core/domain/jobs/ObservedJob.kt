package io.github.ctorres345.hemisphere.core.domain.jobs

import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.JobState
import kotlin.time.Duration

/** What a paused job needs from the user before it can go on. */
enum class JobNeed {
    /** The card it uses is out. */
    Card,

    /** A card is in, and the user has to say that it is the same one ([ResumeJobUseCase]). */
    CardConfirmation,

    /** Its destination is full. */
    Space,

    /** Its archive is locked, and the password is not known: it is never saved ([UnlockJobUseCase]). */
    Password,
}

/**
 * One job as the queue sheet shows it. [failure] is the known error it failed with, if any; [bytesPerSecond]
 * and [timeLeft] are `null` until they can be told.
 */
data class ObservedJob(
    val state: JobState,
    val need: JobNeed? = null,
    val failure: FsError? = null,
    val bytesPerSecond: Long? = null,
    val timeLeft: Duration? = null,
)
