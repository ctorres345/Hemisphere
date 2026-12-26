package io.github.ctorres345.hemisphere.core.jobs.compress

import io.github.ctorres345.hemisphere.core.fs.FsErrorException
import io.github.ctorres345.hemisphere.core.fs.IoDispatcher
import io.github.ctorres345.hemisphere.core.fs.VolumeRepository
import io.github.ctorres345.hemisphere.core.jobs.InternalEntries
import io.github.ctorres345.hemisphere.core.jobs.JobContext
import io.github.ctorres345.hemisphere.core.jobs.JobCursor
import io.github.ctorres345.hemisphere.core.jobs.JobFailedException
import io.github.ctorres345.hemisphere.core.jobs.JobRecord
import io.github.ctorres345.hemisphere.core.jobs.JobRunner
import io.github.ctorres345.hemisphere.core.jobs.JobVolumes
import io.github.ctorres345.hemisphere.core.jobs.RecordType
import io.github.ctorres345.hemisphere.core.jobs.conflict.OldFiles
import io.github.ctorres345.hemisphere.core.jobs.copy.CopySizes
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyTuning
import io.github.ctorres345.hemisphere.core.jobs.copy.CountedCopy
import io.github.ctorres345.hemisphere.core.jobs.copy.awaitProvider
import io.github.ctorres345.hemisphere.core.jobs.copy.discardTempIfMounted
import io.github.ctorres345.hemisphere.core.jobs.fail
import io.github.ctorres345.hemisphere.core.jobs.orFail
import io.github.ctorres345.hemisphere.core.model.ConflictChoice
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.JobProgress
import io.github.ctorres345.hemisphere.core.model.JobRequest
import io.github.ctorres345.hemisphere.core.model.isSamePlaceAs
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import java.io.IOException
import javax.inject.Inject

/**
 * Packs the roots into the zip [JobRequest.newName] in the destination (architecture §4 "Compress"). It is a copy of
 * one file, the zip, which is made while it is copied ([NewZipProvider]), so the temp file, the conflict, a full
 * storage, a pulled card and Undo are the copy's. A file that cannot be read fails the job: half a backup helps nobody.
 */
internal class CompressJobRunner(
    private val volumes: VolumeRepository,
    private val oldFiles: OldFiles,
    ioDispatcher: CoroutineDispatcher,
    sizes: CopySizes,
) : JobRunner {
    private val copy = CountedCopy(volumes, oldFiles, ioDispatcher, sizes.chunk, sizes.checkpoint)

    @Inject
    constructor(
        volumes: VolumeRepository,
        oldFiles: OldFiles,
        @IoDispatcher ioDispatcher: CoroutineDispatcher,
    ) : this(volumes, oldFiles, ioDispatcher, CopySizes(CopyTuning.CHUNK_SIZE, CopyTuning.CHECKPOINT_BYTES))

    override suspend fun run(job: JobContext) {
        val destination = job.request.destination ?: throw JobFailedException(INCOMPLETE)
        val name = job.request.newName ?: throw JobFailedException(INCOMPLETE)
        // The file an earlier run was at is not why this one fails, if it does before it reads any.
        job.progress(job.savedProgress, null)
        val target = volumes.awaitProvider(destination.volume).orFail()
        val limits = volumes.limitsFor(destination.volume).orFail()
        InternalEntries.checkName(name, limits)?.fail()
        val zip = destination.child(name)
        val packing = PackingJob(job, JobVolumes(volumes, job.request))
        // The old zip a Replace gives up can be in a folder that goes in.
        val isOldZip = { path: FsPath -> packing.replaces && path.isSamePlaceAs(zip) }
        val walkOf = { SourceWalk(job.request.roots, { volumes.awaitProvider(it.volume) }, isOldZip) }
        coroutineScope {
            val counting = launch { packing.count(walkOf()) }
            val source = FsResult.Ok(NewZipProvider(name, limits.maxFileSize, walkOf, packing))
            copy.run(packing, destination, target) { source }.end()
            counting.cancel()
        }
    }

    override suspend fun discard(
        request: JobRequest,
        cursor: JobCursor,
    ) = volumes.discardTempIfMounted(cursor)

    override suspend fun cancelled(
        request: JobRequest,
        cursor: JobCursor,
    ): List<JobRecord> {
        discard(request, cursor)
        return oldFiles.unfinished(cursor)
    }

    private companion object {
        const val INCOMPLETE = "The job does not say what the zip is called, or where it goes"
    }
}

/**
 * [job] as the copy of its one file sees it. The first root stands for that file. Progress is told in the entries and
 * bytes that go into the zip, not in the zip's own, and a failure names the entry that could not be read.
 */
private class PackingJob(
    private val job: JobContext,
    private val volumes: JobVolumes,
) : JobContext by job,
    PackingReport {
    override val request = job.request.copy(roots = job.request.roots.take(1))
    override val savedProgress = JobProgress()

    @Volatile private var total: JobProgress? = null
    private var items = 0L
    private var bytes = 0L
    private var bytesTold = 0L
    private var current: FsPath? = null
    private var unreadable: FsPath? = null
    private var error: FsError? = null

    val replaces: Boolean get() = job.conflictOf(request.roots.single())?.choice == ConflictChoice.Replace

    suspend fun count(walk: SourceWalk) {
        total = walk.total()
    }

    override fun started() {
        items = 0
        bytes = 0
        bytesTold = 0
        unreadable = null
        error = null
    }

    override fun at(source: FsPath) {
        current = source
    }

    /** Told here too: of files that pack well it takes many to fill one piece of the zip. */
    override suspend fun read(bytes: Int) {
        this.bytes += bytes
        if (this.bytes - bytesTold < TELL_AFTER) return
        bytesTold = this.bytes
        job.progress(packed, current)
    }

    override fun packed() {
        items++
    }

    override fun failedAt(
        source: FsPath?,
        cause: IOException,
    ) {
        unreadable = source
        error = (cause as? FsErrorException)?.error ?: FsError.Io(cause.message.orEmpty())
    }

    private val packed: JobProgress
        get() = JobProgress(items, total?.itemsTotal, bytes, total?.bytesTotal)

    override suspend fun progress(
        progress: JobProgress,
        currentItem: FsPath?,
    ) = job.progress(packed, current)

    override suspend fun checkpoint(
        cursor: JobCursor,
        progress: JobProgress,
        records: List<JobRecord>,
    ) = job.checkpoint(cursor, packed, records)

    override suspend fun itemFinished(
        cursor: JobCursor,
        progress: JobProgress,
        records: List<JobRecord>,
    ) {
        val isFailed = records.any { it.type == RecordType.Failure }
        if (isFailed) {
            // The copy looks after the card of the first root only.
            volumes.pauseIfGone(error)
            job.progress(packed, unreadable)
        }
        // An old zip that was replaced, or a file added meanwhile, was counted another way.
        if (!isFailed) total = JobProgress(itemsTotal = items, bytesTotal = bytes)
        val named =
            records.map { if (it.type == RecordType.Failure) it.copy(path = unreadable ?: it.path) else it }
        job.itemFinished(cursor, packed, named)
    }

    private companion object {
        const val TELL_AFTER = 1024 * 1024
    }
}
