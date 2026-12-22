package io.github.ctorres345.hemisphere.core.jobs.rename

import io.github.ctorres345.hemisphere.core.fs.VolumeRepository
import io.github.ctorres345.hemisphere.core.jobs.InternalEntries
import io.github.ctorres345.hemisphere.core.jobs.JobContext
import io.github.ctorres345.hemisphere.core.jobs.JobCursor
import io.github.ctorres345.hemisphere.core.jobs.JobRecord
import io.github.ctorres345.hemisphere.core.jobs.JobRunner
import io.github.ctorres345.hemisphere.core.jobs.RecordType
import io.github.ctorres345.hemisphere.core.jobs.fail
import io.github.ctorres345.hemisphere.core.jobs.orFail
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.JobProgress
import io.github.ctorres345.hemisphere.core.model.asConflictSide
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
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
            if (folder.segments.isEmpty()) FsError.InvalidName.fail()
            val name = folder.segments.last()
            volumes.awaitVolume(folder.volume)
            val provider = volumes.providerFor(folder.volume).orFail()
            val refused = InternalEntries.checkName(name, volumes.limitsFor(folder.volume).orFail())
            refused?.fail()
            // A stop waits for this, so a folder that was made always has its Undo step.
            withContext(NonCancellable) {
                val made = provider.createDirectory(folder).orFail()
                val path = folder.parent().child(made.name, made.ref)
                val undo = JobRecord(RecordType.UndoStep, path, left = made.asConflictSide())
                job.itemFinished(JobCursor(), JobProgress(itemsDone = 1, itemsTotal = 1), listOf(undo))
            }
        }
    }
