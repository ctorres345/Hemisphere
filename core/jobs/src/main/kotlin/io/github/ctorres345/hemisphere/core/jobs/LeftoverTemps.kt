package io.github.ctorres345.hemisphere.core.jobs

import io.github.ctorres345.hemisphere.core.fs.FileSystemProvider
import io.github.ctorres345.hemisphere.core.fs.VolumeRepository
import io.github.ctorres345.hemisphere.core.jobs.copy.deleteTemp
import io.github.ctorres345.hemisphere.core.jobs.db.FINISHED
import io.github.ctorres345.hemisphere.core.jobs.db.JobEntity
import io.github.ctorres345.hemisphere.core.jobs.db.StateDatabase
import io.github.ctorres345.hemisphere.core.jobs.db.savedCursor
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.JobId
import io.github.ctorres345.hemisphere.core.model.VolumeId
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Deletes the temp files that copies and moves left on a volume (architecture §4 "Temp files"): each
 * time the volume mounts, and when a job ends. Under the volume's job lock, and only temp paths saved
 * in `state.db` for jobs that are finished, so cannot resume. A temp file an unfinished job names is
 * kept, and one no row names is left alone: another device may be writing it to this card.
 *
 * A deleted temp file's path is forgotten, so "Clear finished" can remove its job.
 */
@Singleton
internal class LeftoverTemps
    @Inject
    constructor(
        database: StateDatabase,
        private val volumes: VolumeRepository,
        private val locks: VolumeLocks,
    ) : MountTask {
        private val dao = database.jobs()
        private val held = ConcurrentHashMap.newKeySet<JobId>()

        /**
         * Keeps [job]'s temp file until [release]. A cancelled move is first settled by its runner, which
         * reads a missing temp file as "renamed into place". Call it before the status is saved.
         */
        fun hold(job: JobId) {
            held += job
        }

        /** The runner has cleaned up after [job]: deletes the temp file it may still have. */
        suspend fun release(job: JobId) {
            held -= job
            val temp = dao.byId(job.value)?.savedCursor()?.tempPath ?: return
            onMount(temp.volume)
        }

        override suspend fun onMount(volume: VolumeId): Boolean {
            if (leftOn(volume).isEmpty()) return true
            val provider = (volumes.providerFor(volume) as? FsResult.Ok)?.value
            return provider != null && locks.withVolumes(setOf(volume)) { deleteOn(volume, provider) }
        }

        /** Tries every temp file left on [volume], even after one fails; `false` when one is worth trying again. */
        private suspend fun deleteOn(
            volume: VolumeId,
            provider: FileSystemProvider,
        ): Boolean {
            val needed = dao.unfinished(FINISHED).mapNotNullTo(mutableSetOf()) { it.savedCursor().tempPath }
            return leftOn(volume)
                .filter { (_, temp) -> temp !in needed }
                .map { (row, temp) ->
                    val result = provider.outcome(provider.deleteTemp(temp), temp)
                    if (result == Removal.Gone) dao.clearTempPath(row.id, FINISHED)
                    result != Removal.TryAgain
                }.all { it }
        }

        private suspend fun leftOn(volume: VolumeId): List<Pair<JobEntity, FsPath>> =
            dao
                .finishedCopiesWithTemp(FINISHED)
                .filter { JobId(it.id) !in held }
                .mapNotNull { row -> row.savedCursor().tempPath?.let { row to it } }
                .filter { (_, temp) -> temp.volume == volume }

        private enum class Removal { Gone, RetryOnNextMount, TryAgain }

        /** `NotFound` counts as gone only while the volume's root answers: a pulled card says it too. */
        private suspend fun FileSystemProvider.outcome(
            result: FsResult<*>,
            temp: FsPath,
        ): Removal =
            when ((result as? FsResult.Err)?.error) {
                null -> {
                    Removal.Gone
                }

                FsError.NotFound -> {
                    val root = FsPath.root(temp.volume, temp.caseInsensitive, temp.idAddressed)
                    if (stat(root) is FsResult.Ok) Removal.Gone else Removal.TryAgain
                }

                FsError.ReadOnly, FsError.AccessDenied, FsError.Unsupported -> {
                    Removal.RetryOnNextMount
                }

                else -> {
                    Removal.TryAgain
                }
            }
    }
