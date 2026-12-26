package io.github.ctorres345.hemisphere.core.jobs.extract

import io.github.ctorres345.hemisphere.core.archive.Archive
import io.github.ctorres345.hemisphere.core.archive.ArchiveOpener
import io.github.ctorres345.hemisphere.core.fs.IoDispatcher
import io.github.ctorres345.hemisphere.core.fs.VolumeRepository
import io.github.ctorres345.hemisphere.core.jobs.InternalEntries
import io.github.ctorres345.hemisphere.core.jobs.JobContext
import io.github.ctorres345.hemisphere.core.jobs.JobCursor
import io.github.ctorres345.hemisphere.core.jobs.JobFailedException
import io.github.ctorres345.hemisphere.core.jobs.JobRecord
import io.github.ctorres345.hemisphere.core.jobs.JobRunner
import io.github.ctorres345.hemisphere.core.jobs.JobVolumes
import io.github.ctorres345.hemisphere.core.jobs.conflict.OldFiles
import io.github.ctorres345.hemisphere.core.jobs.copy.CopySizes
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyTuning
import io.github.ctorres345.hemisphere.core.jobs.copy.CountedCopy
import io.github.ctorres345.hemisphere.core.jobs.copy.WalkPosition
import io.github.ctorres345.hemisphere.core.jobs.copy.awaitProvider
import io.github.ctorres345.hemisphere.core.jobs.copy.discardTempIfMounted
import io.github.ctorres345.hemisphere.core.jobs.fail
import io.github.ctorres345.hemisphere.core.jobs.failure
import io.github.ctorres345.hemisphere.core.jobs.orFail
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.JobRequest
import io.github.ctorres345.hemisphere.core.model.andThen
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * Extracts an archive, the request's one root, into the folder [JobRequest.newName] of its destination
 * (architecture §4 "Extract"). It is a copy whose source is the archive ([ArchiveProvider]), so temp files,
 * conflicts, the space check, pause and Undo are the copy's. An archive that cannot be opened or is a zip bomb fails
 * the job before anything is written, and one that needs a password pauses it. The entries in `Archive.leftOut` are
 * recorded as failed.
 */
internal class ExtractJobRunner(
    private val volumes: VolumeRepository,
    private val oldFiles: OldFiles,
    private val archives: ArchiveOpener,
    private val ioDispatcher: CoroutineDispatcher,
    sizes: CopySizes,
) : JobRunner {
    private val copy = CountedCopy(volumes, oldFiles, ioDispatcher, sizes.chunk, sizes.checkpoint)

    @Inject
    constructor(
        volumes: VolumeRepository,
        oldFiles: OldFiles,
        archives: ArchiveOpener,
        @IoDispatcher ioDispatcher: CoroutineDispatcher,
    ) : this(
        volumes,
        oldFiles,
        archives,
        ioDispatcher,
        CopySizes(CopyTuning.CHUNK_SIZE, CopyTuning.CHECKPOINT_BYTES),
    )

    override suspend fun run(job: JobContext) {
        val root = job.request.roots.single()
        val destination = job.request.destination ?: throw JobFailedException(NO_DESTINATION)
        val name = job.request.newName ?: throw JobFailedException(NO_DESTINATION)
        val target = volumes.awaitProvider(destination.volume).orFail()
        // An archive called ".Trash-hemisphere.zip" would be merged into the Trash.
        InternalEntries.checkName(name, volumes.limitsFor(destination.volume).orFail())?.fail()
        val opened = volumes.awaitProvider(root.volume).andThen { archives.open(it, root, InternalEntries::isReserved) }
        opened.pauseForPassword()
        if (opened is FsResult.Err) JobVolumes(volumes, job.request).pauseIfGone(opened.error)
        val archive = opened.orFail()
        try {
            val watched = TempWatch(job)
            val source =
                FsResult.Ok(
                    ArchiveProvider(
                        archive,
                        root,
                        name,
                        positionOf = { WalkPosition(0, it) },
                    ) { watched.written(target) },
                )
            val walk = copy.run(watched, destination, target) { source }
            val leftOut = archive.leftOutRecords(root)
            if (leftOut.isNotEmpty()) walk.record(leftOut)
            walk.end()
        } finally {
            withContext(NonCancellable + ioDispatcher) { runCatching { archive.close() } }
        }
    }

    /** As a copy's. */
    override suspend fun discard(
        request: JobRequest,
        cursor: JobCursor,
    ) = volumes.discardTempIfMounted(cursor)

    /** As a copy's. */
    override suspend fun cancelled(
        request: JobRequest,
        cursor: JobCursor,
    ): List<JobRecord> {
        discard(request, cursor)
        return oldFiles.unfinished(cursor)
    }

    private companion object {
        const val NO_DESTINATION = "An extraction needs a destination folder and a name for the new one"
    }
}
