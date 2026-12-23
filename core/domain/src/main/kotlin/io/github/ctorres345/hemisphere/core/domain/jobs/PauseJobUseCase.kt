package io.github.ctorres345.hemisphere.core.domain.jobs

import io.github.ctorres345.hemisphere.core.jobs.JobQueue
import io.github.ctorres345.hemisphere.core.model.JobId
import javax.inject.Inject

/** Stops a running job at its next chunk, or holds one that waits for its turn. */
class PauseJobUseCase
    @Inject
    constructor(
        private val jobs: JobQueue,
    ) {
        suspend operator fun invoke(id: JobId) = jobs.pause(id)
    }
