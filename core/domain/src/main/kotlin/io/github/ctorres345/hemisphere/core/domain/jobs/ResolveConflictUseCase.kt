package io.github.ctorres345.hemisphere.core.domain.jobs

import io.github.ctorres345.hemisphere.core.jobs.JobQueue
import io.github.ctorres345.hemisphere.core.model.ConflictChoice
import io.github.ctorres345.hemisphere.core.model.ConflictId
import io.github.ctorres345.hemisphere.core.model.JobId
import javax.inject.Inject

/**
 * Answers the conflict a job waits on (architecture §4 "Conflicts"), and with `applyToAll` its later ones
 * too. A Replace given for a volume with Trash still asks again before it would delete a file for good.
 * `false` when the job does not wait on that conflict any more (a second tap, or a pause that came first),
 * or when it does not offer that choice; then nothing changes.
 */
class ResolveConflictUseCase
    @Inject
    constructor(
        private val jobs: JobQueue,
    ) {
        suspend operator fun invoke(
            job: JobId,
            conflict: ConflictId,
            choice: ConflictChoice,
            applyToAll: Boolean = false,
        ): Boolean = jobs.resolve(job, conflict, choice, applyToAll)
    }
