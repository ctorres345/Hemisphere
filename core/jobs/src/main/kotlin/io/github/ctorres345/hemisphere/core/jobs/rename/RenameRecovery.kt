package io.github.ctorres345.hemisphere.core.jobs.rename

import io.github.ctorres345.hemisphere.core.fs.FileSystemProvider
import io.github.ctorres345.hemisphere.core.fs.VolumeRepository
import io.github.ctorres345.hemisphere.core.jobs.JobQueue
import io.github.ctorres345.hemisphere.core.jobs.VolumeLocks
import io.github.ctorres345.hemisphere.core.jobs.db.StateDatabase
import io.github.ctorres345.hemisphere.core.jobs.db.savedCursor
import io.github.ctorres345.hemisphere.core.jobs.db.savedStatus
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.JobId
import io.github.ctorres345.hemisphere.core.model.JobStatus
import io.github.ctorres345.hemisphere.core.model.VolumeId
import javax.inject.Inject

/**
 * The rename part of the mount scan (architecture §4 "Rename"): until a case-only rename finishes,
 * the user's file is hidden under `.hemisphere-rename-<job>`, so this runs whenever a volume mounts.
 * Under the volume's job lock it looks at every rename job that saved a temp path on [volume]:
 *
 * - not finished (it was killed between its steps and is now `Paused`): resumed through the queue,
 *   once the lock is released, and its runner finishes it from the cursor. This is the one job that
 *   resumes without the user;
 * - finished (`Failed` or `Cancelled`) with its temp still there: there is no way to finish it, so
 *   the temp becomes `Recovered <job>`, with a ` (n)` suffix if that name is taken.
 *
 * A running job holds the same lock across both of its steps, so it is never seen half done. Temps
 * with no job record at all (app data cleared, a card from another device) need a walk of the
 * whole volume; the mount sweep (HEM-50) finds them.
 */
class RenameRecovery
    @Inject
    internal constructor(
        database: StateDatabase,
        private val queue: JobQueue,
        private val volumes: VolumeRepository,
        private val locks: VolumeLocks,
    ) {
        private val dao = database.jobs()

        suspend fun recover(volume: VolumeId) {
            val provider = (volumes.providerFor(volume) as? FsResult.Ok)?.value ?: return
            val resume =
                locks.withVolumes(setOf(volume)) {
                    dao.renamesWithTemp().mapNotNull { row ->
                        val temp = row.savedCursor().tempPath?.takeIf { it.volume == volume }
                        when {
                            temp == null -> {
                                null
                            }

                            !row.savedStatus().isFinished -> {
                                JobId(row.id)
                            }

                            else -> {
                                if (provider.isRenameTemp(temp)) provider.recoverAs(temp, row.id)
                                dao.clearTempPath(row.id, FINISHED)
                                null
                            }
                        }
                    }
                }
            resume.forEach { queue.resume(it) }
        }

        /** Renames [temp] to `Recovered <job>`, or `Recovered <job> (n)` while that is taken. */
        private suspend fun FileSystemProvider.recoverAs(
            temp: FsPath,
            job: Long,
        ) {
            for (n in 1..MAX_SUFFIX) {
                val name = if (n == 1) "$RECOVERED $job" else "$RECOVERED $job ($n)"
                val renamed = rename(temp, name)
                if (renamed !is FsResult.Err || renamed.error != FsError.AlreadyExists) return
            }
        }

        private companion object {
            const val RECOVERED = "Recovered"
            const val MAX_SUFFIX = 100
            val FINISHED = JobStatus.entries.filter { it.isFinished }.map { it.name }
        }
    }
