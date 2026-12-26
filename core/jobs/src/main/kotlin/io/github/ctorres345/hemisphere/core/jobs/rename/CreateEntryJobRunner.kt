package io.github.ctorres345.hemisphere.core.jobs.rename

import io.github.ctorres345.hemisphere.core.fs.FileSystemProvider
import io.github.ctorres345.hemisphere.core.fs.VolumeRepository
import io.github.ctorres345.hemisphere.core.jobs.InternalEntries
import io.github.ctorres345.hemisphere.core.jobs.JobContext
import io.github.ctorres345.hemisphere.core.jobs.JobCursor
import io.github.ctorres345.hemisphere.core.jobs.JobRecord
import io.github.ctorres345.hemisphere.core.jobs.JobRunner
import io.github.ctorres345.hemisphere.core.jobs.RecordType
import io.github.ctorres345.hemisphere.core.jobs.copy.awaitProvider
import io.github.ctorres345.hemisphere.core.jobs.fail
import io.github.ctorres345.hemisphere.core.jobs.orFail
import io.github.ctorres345.hemisphere.core.jobs.trash.writeNew
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobProgress
import io.github.ctorres345.hemisphere.core.model.andThen
import io.github.ctorres345.hemisphere.core.model.asConflictSide
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * Makes the folder, or the empty file, that is the request's one root (architecture §4 "New folder").
 * A short job: it runs at once. The name is checked against the volume's limits again, as a backstop to the use
 * case; a taken name fails the job with `AlreadyExists`. It writes one Undo step, the new entry.
 */
internal class CreateEntryJobRunner
    @Inject
    constructor(
        private val volumes: VolumeRepository,
    ) : JobRunner {
        override suspend fun run(job: JobContext) {
            val entry = job.request.roots.single()
            if (entry.segments.isEmpty()) FsError.InvalidName.fail()
            val name = entry.segments.last()
            val provider = volumes.awaitProvider(entry.volume).orFail()
            val refused = InternalEntries.checkName(name, volumes.limitsFor(entry.volume).orFail())
            refused?.fail()
            // A stop waits for this, so an entry that was made always has its Undo step.
            withContext(NonCancellable) {
                val isFile = job.request.kind == JobKind.CreateFile
                val made = (if (isFile) provider.createFile(entry) else provider.createDirectory(entry)).orFail()
                val path = entry.parent().child(made.name, made.ref)
                val undo = JobRecord(RecordType.UndoStep, path, left = made.asConflictSide())
                job.itemFinished(JobCursor(), JobProgress(itemsDone = 1, itemsTotal = 1), listOf(undo))
            }
        }
    }

/** Makes an empty file, never in place of one that is there. */
private suspend fun FileSystemProvider.createFile(path: FsPath): FsResult<Entry> =
    writeNew(path, ByteArray(0)).andThen { stat(path) }
