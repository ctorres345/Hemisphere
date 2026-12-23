package io.github.ctorres345.hemisphere.core.domain.jobs

import io.github.ctorres345.hemisphere.core.jobs.JobQueue
import io.github.ctorres345.hemisphere.core.model.JobId
import javax.inject.Inject

/**
 * Puts a paused job back in the queue. Pass `sameCard` only when the user said that the card now in is the
 * one the job was using ([JobNeed.CardConfirmation]).
 */
class ResumeJobUseCase
    @Inject
    constructor(
        private val jobs: JobQueue,
    ) {
        suspend operator fun invoke(
            id: JobId,
            sameCard: Boolean = false,
        ) = jobs.resume(id, sameVolume = sameCard)
    }
