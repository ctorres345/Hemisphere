package io.github.ctorres345.hemisphere.core.jobs.undo

import io.github.ctorres345.hemisphere.core.fs.FileSystemProvider
import io.github.ctorres345.hemisphere.core.fs.VolumeRepository
import io.github.ctorres345.hemisphere.core.jobs.JobContext
import io.github.ctorres345.hemisphere.core.jobs.JobCursor
import io.github.ctorres345.hemisphere.core.jobs.JobFailedException
import io.github.ctorres345.hemisphere.core.jobs.JobRunner
import io.github.ctorres345.hemisphere.core.jobs.VolumeLocks
import io.github.ctorres345.hemisphere.core.jobs.copy.awaitProvider
import io.github.ctorres345.hemisphere.core.jobs.db.StateDatabase
import io.github.ctorres345.hemisphere.core.jobs.fail
import io.github.ctorres345.hemisphere.core.jobs.orFail
import io.github.ctorres345.hemisphere.core.jobs.trash.TrashSupport
import io.github.ctorres345.hemisphere.core.jobs.trash.entries
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.JobProgress
import javax.inject.Inject

/**
 * Removes the new folder that is the request's one root, only while it is empty (architecture §4 "New
 * folder"); else it is kept and the job fails saying so. A volume with no atomic call for that (SAF) sends the
 * empty folder to Trash instead: a file that arrives in the meantime is then in Trash, never lost.
 */
internal class UndoNewFolderJobRunner(
    private val volumes: VolumeRepository,
    private val trash: UndoTrash,
) : JobRunner {
    @Inject
    constructor(
        volumes: VolumeRepository,
        locks: VolumeLocks,
        support: TrashSupport,
        database: StateDatabase,
    ) : this(volumes, UndoTrash(locks, support, database.trash()))

    override suspend fun run(job: JobContext) {
        val folder = job.request.roots.single()
        val provider = volumes.awaitProvider(folder.volume).orFail()
        when (val removed = provider.deleteEmptyFolder(folder)) {
            is FsResult.Ok -> {
                if (!removed.value) throw JobFailedException(UndoProblem.NOT_EMPTY)
            }

            is FsResult.Err -> {
                when (removed.error) {
                    FsError.Unsupported -> sendToTrash(provider, folder)
                    FsError.NotFound -> throw JobFailedException(UndoProblem.CHANGED)
                    else -> removed.error.fail()
                }
            }
        }
        job.itemFinished(JobCursor(), JobProgress(itemsDone = 1, itemsTotal = 1))
    }

    private suspend fun sendToTrash(
        provider: FileSystemProvider,
        folder: FsPath,
    ) {
        val gone = provider.problemAt(folder, left = null)
        val inside = provider.entries(folder, missingIsEmpty = false)
        val problem =
            when {
                gone != null -> gone.text
                inside == null -> UndoProblem.FOLDER_KEPT
                inside.isNotEmpty() -> UndoProblem.NOT_EMPTY
                trash.setAside(folder, null) {} != null -> UndoProblem.FOLDER_KEPT
                else -> null
            }
        if (problem != null) throw JobFailedException(problem)
    }
}
