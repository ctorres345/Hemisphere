package io.github.ctorres345.hemisphere.core.domain.jobs

import io.github.ctorres345.hemisphere.core.jobs.JobQueue
import io.github.ctorres345.hemisphere.core.model.JobStatus
import javax.inject.Inject

/** Whether a job would be interrupted if the app closed now: one that runs, waits for its turn or for an answer. */
class HasActiveJobsUseCase
    @Inject
    constructor(
        private val jobs: JobQueue,
    ) {
        operator fun invoke(): Boolean =
            jobs.observe().value.any { !it.status.isFinished && it.status != JobStatus.Paused }
    }
