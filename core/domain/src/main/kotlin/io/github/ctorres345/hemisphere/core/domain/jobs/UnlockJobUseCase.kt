package io.github.ctorres345.hemisphere.core.domain.jobs

import io.github.ctorres345.hemisphere.core.domain.files.isLocked
import io.github.ctorres345.hemisphere.core.fs.VolumeRepository
import io.github.ctorres345.hemisphere.core.jobs.JobQueue
import io.github.ctorres345.hemisphere.core.model.ArchivePassword
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.JobState
import io.github.ctorres345.hemisphere.core.model.archive
import javax.inject.Inject

/**
 * Gives a job that waits for a password ([JobNeed.Password]) the one of its archive, and resumes it. A wrong
 * one is `PasswordNeeded`. A job that reads from several locked archives asks again for the next one.
 */
class UnlockJobUseCase
    @Inject
    constructor(
        private val volumes: VolumeRepository,
        private val jobs: JobQueue,
    ) {
        suspend operator fun invoke(
            job: JobState,
            password: ArchivePassword,
        ): FsResult<Unit> {
            // Extract reads the archive that is its root, a copy the ones that its roots are in.
            val archives = job.roots.map { it.archive ?: it }.distinct()
            val locked = archives.firstOrNull { volumes.isLocked(it) }
            val opened = if (locked == null) FsResult.Ok(Unit) else volumes.unlock(locked, password)
            if (opened is FsResult.Ok) jobs.resume(job.id)
            return opened
        }
    }
