package io.github.ctorres345.hemisphere.core.jobs.rename

import io.github.ctorres345.hemisphere.core.fs.FileSystemProvider
import io.github.ctorres345.hemisphere.core.fs.VolumeRepository
import io.github.ctorres345.hemisphere.core.jobs.JobQueue
import io.github.ctorres345.hemisphere.core.jobs.MountTask
import io.github.ctorres345.hemisphere.core.jobs.VolumeLocks
import io.github.ctorres345.hemisphere.core.jobs.db.JobEntity
import io.github.ctorres345.hemisphere.core.jobs.db.StateDatabase
import io.github.ctorres345.hemisphere.core.jobs.db.savedCursor
import io.github.ctorres345.hemisphere.core.jobs.db.savedRequest
import io.github.ctorres345.hemisphere.core.jobs.db.savedStatus
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.JobId
import io.github.ctorres345.hemisphere.core.model.JobStatus
import io.github.ctorres345.hemisphere.core.model.VolumeId
import javax.inject.Inject

/**
 * The rename task of the mount scan (architecture §4 "Rename"): until a case-only rename finishes,
 * the user's file is hidden under `.hemisphere-rename-<job>`, so this runs whenever a volume mounts.
 * Under the volume's job lock it looks at every rename job that saved a temp path on the volume:
 *
 * - not finished (it was killed between its steps and is now `Paused`): resumed through the queue,
 *   once the lock is released, and its runner finishes it from the cursor. This is the one job that
 *   resumes without the user;
 * - finished with its temp still there: a `Cancelled` one gets its old name back; a `Failed` one
 *   gets its new name, else its old one. When those names are taken there is no way to finish it,
 *   so the temp becomes `Recovered <job>`, with a ` (n)` suffix while that name is taken.
 *
 * The saved temp path is forgotten only once the temp is gone or renamed; when the volume cannot
 * tell (an I/O error), the row is kept and the scan tries again. A running job holds the same lock across
 * both of its steps, so it is never seen half done. Temps with no job record at all (app data
 * cleared, a card from another device) need a walk of the whole volume; the mount sweep (HEM-50)
 * finds them.
 */
internal class RenameRecovery
    @Inject
    constructor(
        database: StateDatabase,
        private val queue: JobQueue,
        private val volumes: VolumeRepository,
        private val locks: VolumeLocks,
    ) : MountTask {
        private val dao = database.jobs()

        override suspend fun onMount(volume: VolumeId): Boolean {
            if (!hasTempOn(volume)) return true
            val provider = (volumes.providerFor(volume) as? FsResult.Ok)?.value
            return provider != null && settleOn(volume, provider)
        }

        /** Resumes unfinished renames and settles finished ones; `false` while a temp could not be settled. */
        private suspend fun settleOn(
            volume: VolumeId,
            provider: FileSystemProvider,
        ): Boolean {
            val resume = mutableListOf<JobId>()
            var settled = true
            locks.withVolumes(setOf(volume)) {
                for (row in dao.renamesWithTemp()) {
                    val temp = row.tempOn(volume) ?: continue
                    if (!row.savedStatus().isFinished) {
                        resume += JobId(row.id)
                    } else if (provider.settle(temp, row)) {
                        dao.clearTempPath(row.id, FINISHED)
                    } else {
                        settled = false
                    }
                }
            }
            resume.forEach { queue.resume(it) }
            return settled
        }

        private suspend fun hasTempOn(volume: VolumeId): Boolean =
            dao.renamesWithTemp().any { it.tempOn(volume) != null }

        private fun JobEntity.tempOn(volume: VolumeId): FsPath? = savedCursor().tempPath?.takeIf { it.volume == volume }

        /** Brings a finished job's temp out of hiding; `true` once nothing is left hidden. */
        private suspend fun FileSystemProvider.settle(
            temp: FsPath,
            row: JobEntity,
        ): Boolean =
            when (val state = tempState(temp)) {
                TempState.Gone -> {
                    true
                }

                is TempState.Unknown -> {
                    false
                }

                is TempState.Present -> {
                    namesToTry(row).any { rename(state.path, it) is FsResult.Ok } ||
                        renameToRecovered(state.path, row.id)
                }
            }

        /**
         * A cancelled rename goes back to its old name. One that failed (its volume was out, or an
         * error stopped it) still finishes to its new name when it can, else gets its old name back.
         */
        private fun namesToTry(row: JobEntity): List<String> {
            val request = row.savedRequest()
            val oldName = request?.roots?.singleOrNull()?.name
            val newName = request?.newName.takeUnless { row.savedStatus() == JobStatus.Cancelled }
            return listOfNotNull(newName, oldName)
        }

        private companion object {
            val FINISHED = JobStatus.entries.filter { it.isFinished }.map { it.name }
        }
    }
