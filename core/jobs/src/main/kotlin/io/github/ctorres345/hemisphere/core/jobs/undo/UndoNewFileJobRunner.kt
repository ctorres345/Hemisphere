package io.github.ctorres345.hemisphere.core.jobs.undo

import io.github.ctorres345.hemisphere.core.fs.VolumeRepository
import io.github.ctorres345.hemisphere.core.jobs.JobContext
import io.github.ctorres345.hemisphere.core.jobs.JobCursor
import io.github.ctorres345.hemisphere.core.jobs.JobFailedException
import io.github.ctorres345.hemisphere.core.jobs.JobRunner
import io.github.ctorres345.hemisphere.core.jobs.copy.awaitProvider
import io.github.ctorres345.hemisphere.core.jobs.orFail
import io.github.ctorres345.hemisphere.core.jobs.trash.isNotFound
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.JobProgress
import javax.inject.Inject

/**
 * Removes the new file that is the request's one root, only while it is empty (architecture §4 "New folder");
 * else it is kept and the job fails saying so. No provider deletes a file only if it is empty, so its size is read
 * right before the delete.
 */
internal class UndoNewFileJobRunner
    @Inject
    constructor(
        private val volumes: VolumeRepository,
    ) : JobRunner {
        override suspend fun run(job: JobContext) {
            val file = job.request.roots.single()
            val provider = volumes.awaitProvider(file.volume).orFail()
            val found = provider.stat(file)
            if (found.isNotFound()) throw JobFailedException(UndoProblem.CHANGED)
            val entry = found.orFail()
            when {
                entry.kind != Entry.Kind.File -> throw JobFailedException(UndoProblem.CHANGED)
                entry.size != 0L -> throw JobFailedException(UndoProblem.FILE_NOT_EMPTY)
            }
            provider.delete(file).orFail()
            job.itemFinished(JobCursor(), JobProgress(itemsDone = 1, itemsTotal = 1))
        }
    }
