package io.github.ctorres345.hemisphere.core.jobs.rename

import io.github.ctorres345.hemisphere.core.fs.VolumeRepository
import io.github.ctorres345.hemisphere.core.jobs.InternalEntries
import io.github.ctorres345.hemisphere.core.jobs.JobContext
import io.github.ctorres345.hemisphere.core.jobs.JobCursor
import io.github.ctorres345.hemisphere.core.jobs.JobFailedException
import io.github.ctorres345.hemisphere.core.jobs.JobRecord
import io.github.ctorres345.hemisphere.core.jobs.JobRunner
import io.github.ctorres345.hemisphere.core.jobs.RecordType
import io.github.ctorres345.hemisphere.core.jobs.copy.describe
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.JobProgress
import javax.inject.Inject

/**
 * Makes the folder that is the request's one root (architecture §4 "New folder"). A short job: it
 * runs at once. The name is checked against the volume's limits again, as a backstop to the use
 * case; a taken name fails the job with `AlreadyExists`. It writes one Undo step, the new folder.
 */
internal class CreateFolderJobRunner
    @Inject
    constructor(
        private val volumes: VolumeRepository,
    ) : JobRunner {
        override suspend fun run(job: JobContext) {
            val folder = job.request.roots.single()
            // The volume root has no name; an empty name is refused as InvalidName below.
            val name = folder.name.orEmpty()
            val provider = volumes.providerFor(folder.volume).orFail()
            val refused = InternalEntries.checkName(name, volumes.limitsFor(folder.volume).orFail())
            if (refused != null) throw JobFailedException(describe(refused))
            val made = provider.createDirectory(folder).orFail()
            val undo = JobRecord(RecordType.UndoStep, folder.parent().child(made.name, made.ref))
            job.itemFinished(JobCursor(), JobProgress(itemsDone = 1, itemsTotal = 1), listOf(undo))
        }

        private fun <T> FsResult<T>.orFail(): T =
            when (this) {
                is FsResult.Ok -> value
                is FsResult.Err -> throw JobFailedException(describe(error))
            }
    }
