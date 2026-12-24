package io.github.ctorres345.hemisphere.core.domain.jobs

import io.github.ctorres345.hemisphere.core.jobs.JobQueue
import io.github.ctorres345.hemisphere.core.model.JobId
import javax.inject.Inject

/** Saves that the user was shown that these jobs failed, so the progress chip stops saying it. */
class MarkFailuresSeenUseCase
    @Inject
    constructor(
        private val jobs: JobQueue,
    ) {
        suspend operator fun invoke(ids: Set<JobId>) = jobs.markFailuresSeen(ids)
    }
