package io.github.ctorres345.hemisphere.core.domain.jobs

import io.github.ctorres345.hemisphere.core.jobs.JobQueue
import javax.inject.Inject

/** Takes the finished jobs off the list. */
class ClearFinishedUseCase
    @Inject
    constructor(
        private val jobs: JobQueue,
    ) {
        suspend operator fun invoke() = jobs.clearFinished()
    }
