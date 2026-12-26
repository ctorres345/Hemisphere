package io.github.ctorres345.hemisphere.core.jobs.extract

import io.github.ctorres345.hemisphere.core.archive.Archive
import io.github.ctorres345.hemisphere.core.archive.Archives
import io.github.ctorres345.hemisphere.core.archive.joined
import io.github.ctorres345.hemisphere.core.fs.FileSystemProvider
import io.github.ctorres345.hemisphere.core.fs.IoDispatcher
import io.github.ctorres345.hemisphere.core.fs.RandomAccessOpener
import io.github.ctorres345.hemisphere.core.fs.SeekableSource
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
import io.github.ctorres345.hemisphere.core.jobs.copy.awaitProvider
import io.github.ctorres345.hemisphere.core.jobs.copy.discardTempIfMounted
import io.github.ctorres345.hemisphere.core.jobs.fail
import io.github.ctorres345.hemisphere.core.jobs.failure
import io.github.ctorres345.hemisphere.core.jobs.orFail
import io.github.ctorres345.hemisphere.core.model.ArchiveType
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.JobProgress
import io.github.ctorres345.hemisphere.core.model.JobRequest
import io.github.ctorres345.hemisphere.core.model.andThen
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import javax.inject.Inject
import kotlin.coroutines.CoroutineContext

/**
 * Extracts an archive, the request's one root, into the folder [JobRequest.newName] of its destination
 * (architecture §4 "Extract"). It is a copy whose source is the archive ([ArchiveProvider]), so temp files,
 * conflicts, the space check, pause and Undo are the copy's. An archive that cannot be opened, needs a password or
 * is a zip bomb fails the job before anything is written. The entries in `Archive.leftOut` are recorded as failed.
 */
internal class ExtractJobRunner(
    private val volumes: VolumeRepository,
    private val oldFiles: OldFiles,
    private val archives: Archives,
    private val files: RandomAccessOpener,
    private val ioDispatcher: CoroutineDispatcher,
    sizes: CopySizes,
) : JobRunner {
    private val copy = CountedCopy(volumes, oldFiles, ioDispatcher, sizes.chunk, sizes.checkpoint)

    @Inject
    constructor(
        volumes: VolumeRepository,
        oldFiles: OldFiles,
        archives: Archives,
        files: RandomAccessOpener,
        @IoDispatcher ioDispatcher: CoroutineDispatcher,
    ) : this(
        volumes,
        oldFiles,
        archives,
        files,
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
        val opened = open(root)
        if (opened is FsResult.Err) JobVolumes(volumes, job.request).pauseIfGone(opened.error)
        val archive = opened.orFail()
        try {
            val watched = TempWatch(job)
            val source =
                FsResult.Ok(
                    ArchiveProvider(archive, root, name) {
                        watched.temp?.let { target.openRead(it) } ?: FsResult.Err(FsError.NotFound)
                    },
                )
            val walk = copy.run(watched, destination, target) { source }
            val leftOut = archive.leftOut.take(MAX_LEFT_OUT_RECORDS)
            // The whole text as one name: it is only told, and must never be a path that something could follow.
            if (leftOut.isNotEmpty()) walk.record(leftOut.map { failure(root.child(it), FsError.Unsafe) })
            walk.end()
        } finally {
            withContext(NonCancellable + ioDispatcher) { runCatching { archive.close() } }
        }
    }

    /**
     * Opening can take minutes: a packed tar is unpacked once for its list, and storage that cannot seek has the
     * archive copied first. A stop ends that at the next read ([StoppableSource]). Otherwise an opened archive always
     * reaches the caller, who closes it.
     */
    private suspend fun open(root: FsPath): FsResult<Archive> {
        val fileName = root.name.orEmpty()
        val type = ArchiveType.of(fileName) ?: return FsResult.Err(FsError.Unsupported)
        val context = currentCoroutineContext()
        return volumes.awaitProvider(root.volume).andThen { provider ->
            withContext(NonCancellable + ioDispatcher) {
                suspend fun openAs(parts: List<FsPath>) =
                    openParts(provider, parts, context).andThen {
                        archives.open(
                            type,
                            StoppableSource(it, context),
                            name = ArchiveType.folderName(fileName).orEmpty(),
                            refuses = InternalEntries::isReserved,
                        )
                    }
                // By itself first: whole archives can be called `part1` and `part2` too.
                val alone = openAs(listOf(root))
                if (!alone.isDamaged()) return@withContext alone
                partsOf(provider, root, context).andThen { parts ->
                    val before = parts.takeWhile { it != root }
                    val withoutRoot = if (before.isEmpty()) alone else openAs(before)
                    when {
                        // Those are a whole set, so this file is no part of it.
                        withoutRoot is FsResult.Ok -> alone.also { runCatching { withoutRoot.value.close() } }

                        parts.size == 1 || !withoutRoot.isDamaged() -> withoutRoot

                        else -> openAs(parts)
                    }
                }
            }
        }
    }

    private fun FsResult<*>.isDamaged() = this is FsResult.Err && error == FsError.Damaged

    private suspend fun openParts(
        provider: FileSystemProvider,
        parts: List<FsPath>,
        context: CoroutineContext,
    ): FsResult<SeekableSource> {
        val opened = mutableListOf<SeekableSource>()
        var areAllOpen = false
        try {
            for (part in parts) {
                when (val source = files.open(provider, part, ensureActive = context::ensureActive)) {
                    is FsResult.Ok -> opened += source.value
                    is FsResult.Err -> return source
                }
            }
            return FsResult.Ok(joined(opened)).also { areAllOpen = true }
        } finally {
            // Also when the job is stopped.
            if (!areAllOpen) opened.forEach { runCatching { it.close() } }
        }
    }

    /** The archive at [root] and the other files of the same folder that are parts of it, by their names. */
    private suspend fun partsOf(
        provider: FileSystemProvider,
        root: FsPath,
        context: CoroutineContext,
    ): FsResult<List<FsPath>> {
        val name = root.name.orEmpty()
        if (!ArchiveType.mayHaveParts(name)) return FsResult.Ok(listOf(root))
        val beside = mutableMapOf<String, Entry>()
        var failure: FsResult.Err? = null
        provider.list(root.parent()).collect { batch ->
            context.ensureActive()
            when (batch) {
                is FsResult.Ok -> batch.value.filter { it.kind == Entry.Kind.File }.associateByTo(beside) { it.name }
                is FsResult.Err -> failure = batch
            }
        }
        return failure ?: FsResult.Ok(
            ArchiveType.partsOf(name, beside.keys).map { part ->
                if (part == name) root else root.parent().child(part, beside.getValue(part).ref)
            },
        )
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

        /** One record each, but an archive made of nothing else must not fill the database. */
        const val MAX_LEFT_OUT_RECORDS = 1000
    }
}

/**
 * [job], keeping the path of the newest temp file: the one a copy goes on with, after a resume or after it asked about
 * a name that was taken while it wrote.
 */
private class TempWatch(
    private val job: JobContext,
) : JobContext by job {
    var temp: FsPath? = job.cursor.tempPath
        private set

    override suspend fun checkpoint(
        cursor: JobCursor,
        progress: JobProgress,
        records: List<JobRecord>,
    ) {
        cursor.tempPath?.let { temp = it }
        job.checkpoint(cursor, progress, records)
    }
}

/**
 * [source], whose reads end with a `CancellationException` once the job in [context] is stopped. One read of an
 * extracted file can go through much of the archive, which no check between the reads would end.
 */
private class StoppableSource(
    private val source: SeekableSource,
    private val context: CoroutineContext,
) : SeekableSource by source {
    override fun read(into: ByteBuffer): Int {
        context.ensureActive()
        return source.read(into)
    }

    override fun size(): Long {
        context.ensureActive()
        return source.size()
    }
}
