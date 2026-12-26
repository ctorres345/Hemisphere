package io.github.ctorres345.hemisphere.core.jobs.copy

import io.github.ctorres345.hemisphere.core.fs.FileSystemProvider
import io.github.ctorres345.hemisphere.core.fs.SeekableSource
import io.github.ctorres345.hemisphere.core.fs.Sink
import io.github.ctorres345.hemisphere.core.fs.Source
import io.github.ctorres345.hemisphere.core.fs.WriteMode
import io.github.ctorres345.hemisphere.core.fs.testing.FakeVolumeRepository
import io.github.ctorres345.hemisphere.core.fs.testing.InMemoryProvider
import io.github.ctorres345.hemisphere.core.jobs.InternalEntries
import io.github.ctorres345.hemisphere.core.jobs.JobsTestKit
import io.github.ctorres345.hemisphere.core.jobs.RoomJobQueue
import io.github.ctorres345.hemisphere.core.jobs.answer
import io.github.ctorres345.hemisphere.core.jobs.archiveOpener
import io.github.ctorres345.hemisphere.core.jobs.awaitStatus
import io.github.ctorres345.hemisphere.core.jobs.db.RecordEntity
import io.github.ctorres345.hemisphere.core.jobs.id
import io.github.ctorres345.hemisphere.core.jobs.onlyJob
import io.github.ctorres345.hemisphere.core.model.ConflictChoice
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.JobId
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobRequest
import io.github.ctorres345.hemisphere.core.model.JobState
import io.github.ctorres345.hemisphere.core.model.JobStatus
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.model.VolumeLimits
import io.github.ctorres345.hemisphere.core.model.andThen
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.withTimeout
import java.io.FilterInputStream
import java.io.FilterOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * A copy runner over an [InMemoryProvider] seen through [TestProvider], behind a real queue on an
 * in-memory `state.db`. Chunks are [CHUNK] bytes and a checkpoint lands every [CHECKPOINT] bytes,
 * so a few dozen bytes exercise every boundary.
 */
internal class CopyTestKit(
    limits: VolumeLimits = VolumeLimits.NONE,
    idAddressed: Boolean = false,
) {
    val memory = InMemoryProvider(clock = { NOW }, caseInsensitive = limits.caseInsensitive, idAddressed = idAddressed)
    val provider = TestProvider(memory)
    val jobs = JobsTestKit()
    val volumes = FakeVolumeRepository(provider, root, limits)
    val runner = CopyJobRunner(volumes, jobs.oldFiles(volumes), archiveOpener(), Dispatchers.IO, CHUNK, CHECKPOINT)

    /** Made on first use, so rows saved before it are loaded as an earlier run left them. */
    val queue: RoomJobQueue by lazy { jobs.queue(mapOf(JobKind.Copy to runner), volumes = volumes) }

    suspend fun enqueue(request: JobRequest): JobId = queue.enqueue(request).id()

    /**
     * Queues [request] and waits until it ends; returns its id and how it ended. [answer] is given to its
     * first conflict, for all of them.
     */
    suspend fun copyAndWait(
        request: JobRequest,
        answer: ConflictChoice? = null,
    ): Pair<JobId, JobStatus> {
        val id = enqueue(request)
        answer?.let { queue.answer(id, it, applyToAll = true) }
        return id to awaitEnd(id)
    }

    suspend fun awaitEnd(id: JobId): JobStatus =
        withTimeout(TIMEOUT_MS) {
            queue
                .observe()
                .first { list -> list.any { it.id == id && it.status.isFinished } }
                .first { it.id == id }
                .status
        }

    suspend fun awaitStatus(
        id: JobId,
        status: JobStatus,
    ) = queue.awaitStatus(id, status)

    /** The one job of this kit as the queue shows it. */
    fun state(): JobState = queue.onlyJob()

    /** Slows the copy at its checkpoints until the totals show, so the count ends while bytes still move. */
    fun slowUntilCounted() {
        provider.beforeFlush = { if (state().progress.bytesTotal == null) Thread.sleep(SLOW_MS) }
    }

    suspend fun records(id: JobId): List<RecordEntity> = jobs.database.jobs().records(id.value)

    /** Every name left in [folder], to check that no temp file stayed behind. */
    suspend fun names(folder: FsPath): List<String> {
        val names = mutableListOf<String>()
        memory.list(folder).collect { batch -> (batch as? FsResult.Ok)?.value?.forEach { names += it.name } }
        return names.sorted()
    }

    suspend fun entry(path: FsPath): Entry? = (memory.stat(path) as? FsResult.Ok)?.value

    /** Puts a file where the volume's Trash folder was, so it has no Trash from now on. */
    suspend fun loseTrash() {
        val trash = root.child(InternalEntries.TRASH_FOLDER)
        memory.delete(trash)
        memory.putFile(trash, bytes(1))
    }

    fun close() = jobs.close()

    companion object {
        const val CHUNK = 4
        const val CHECKPOINT = 8L
        const val TIMEOUT_MS = 10_000L
        private const val SLOW_MS = 20L
        val NOW: Instant = Instant.parse("2026-12-17T00:00:00Z")
        val OLD: Instant = Instant.parse("2020-01-02T03:04:05Z")
        val root: FsPath = FsPath.root(VolumeId("v"))
        val src: FsPath = root.child("src")
        val dst: FsPath = root.child("dst")

        fun bytes(
            size: Int,
            seed: Int = 1,
        ): ByteArray = ByteArray(size) { ((it * 7 + seed) % 251).toByte() }

        fun copyRequest(
            vararg roots: FsPath,
            to: FsPath = dst,
        ) = JobRequest(JobKind.Copy, roots.toList(), to)
    }
}

/**
 * Passes every call to [inner] and lets a test see or bend the streams: [readOffsets] lists each
 * `openRead` offset; [dropWrites] makes the next sinks lose one byte of every write; [gate] stops
 * the next source after some bytes until the test releases it; [afterFirstRead] runs once a source
 * returned its first chunk; [flushedBytes] is how many bytes the last sink had written when it was
 * last flushed (`-1` before any flush), and [beforeFlush] runs at each flush before that is updated;
 * [beforeRename] runs once before the next rename; [growOnStat] makes one path's `stat` lie;
 * [beforeStat] runs before every `stat`, and [beforeMove] once before the next `move`;
 * [errorAfterMove] is what the next `move` returns although it moved the entry; with
 * [claimsFreeSpace] the volume reports endless space, so only a write finds out it is full; [writeModes] lists how
 * each file was opened to write; [randomAccessError] is what `openRandomAccess` answers instead of opening, and
 * [afterRandomAccess] runs once after it opened a file. While [isPulled], every `stat` and every read of such a file
 * fails, as on a card that was just pulled.
 */
internal class TestProvider(
    private val inner: InMemoryProvider,
) : FileSystemProvider by inner {
    val readOffsets = mutableListOf<Long>()

    val writeModes: MutableList<WriteMode> = CopyOnWriteArrayList()

    @Volatile var randomAccessError: FsError? = null

    @Volatile var afterRandomAccess: (() -> Unit)? = null

    private val sourcesOpen = AtomicInteger()

    /** How many files `openRandomAccess` opened that are not closed. */
    val openSources: Int get() = sourcesOpen.get()

    @Volatile var isPulled = false

    /** Runs before a file is opened to read, and is what `openRead` answers instead when it gives an error. */
    @Volatile var onOpenRead: ((FsPath) -> FsError?)? = null

    /** A folder that cannot be listed, and why. */
    @Volatile var listError: Pair<FsPath, FsError>? = null

    @Volatile var dropWrites = 0

    @Volatile var gate: ReadGate? = null

    @Volatile var afterFirstRead: (() -> Unit)? = null

    val flushedBytes = AtomicLong(-1)

    @Volatile var beforeFlush: (() -> Unit)? = null

    @Volatile var beforeRename: (suspend () -> Unit)? = null

    /** A file whose `stat` reports one byte more than it holds, as a lying backend would. */
    @Volatile var growOnStat: FsPath? = null

    @Volatile var beforeStat: (suspend (FsPath) -> Unit)? = null

    @Volatile var beforeMove: (suspend () -> Unit)? = null

    @Volatile var afterMove: (suspend () -> Unit)? = null

    /** Runs once the next folder is made, before the caller hears of it. */
    @Volatile var afterCreateDirectory: (suspend () -> Unit)? = null

    @Volatile var errorAfterMove: FsError? = null

    /**
     * Holds the counting pass at the root [path] until the returned hold is released. Only the count
     * looks at a later root while the walk is in an earlier one, so [path] must not be the first root.
     */
    fun holdCountAt(path: FsPath): StatHold {
        val hold = StatHold()
        beforeStat = { if (it == path && hold.reached.complete(Unit)) hold.released.await() }
        return hold
    }

    @Volatile var claimsFreeSpace = false

    /** Every `syncFolder` and `delete` in the order they came, as `"sync <path>"` and `"delete <path>"`. */
    val syncsAndDeletes: MutableList<String> = CopyOnWriteArrayList()

    /** What every `syncFolder` answers instead of syncing. */
    @Volatile var syncError: FsError? = null

    override suspend fun syncFolder(path: FsPath): FsResult<Unit> {
        syncsAndDeletes += "sync $path"
        return syncError?.let { FsResult.Err(it) } ?: inner.syncFolder(path)
    }

    override suspend fun delete(path: FsPath): FsResult<Unit> {
        syncsAndDeletes += "delete $path"
        return inner.delete(path)
    }

    override suspend fun freeSpace(volume: VolumeId): FsResult<Long?> =
        if (claimsFreeSpace) FsResult.Ok(Long.MAX_VALUE) else inner.freeSpace(volume)

    override suspend fun createDirectory(path: FsPath): FsResult<Entry> =
        inner.createDirectory(path).also {
            val hook = afterCreateDirectory
            afterCreateDirectory = null
            hook?.invoke()
        }

    override suspend fun move(
        from: FsPath,
        to: FsPath,
    ): FsResult<Entry> {
        beforeMove?.also { beforeMove = null }?.invoke()
        val moved = inner.move(from, to)
        afterMove?.also { afterMove = null }?.invoke()
        return errorAfterMove?.also { errorAfterMove = null }?.let { FsResult.Err(it) } ?: moved
    }

    override suspend fun stat(path: FsPath): FsResult<Entry> {
        beforeStat?.invoke(path)
        val found = if (isPulled) FsResult.Err(FsError.Io("pulled")) else inner.stat(path)
        val entry = (found as? FsResult.Ok)?.value ?: return found
        return if (path == growOnStat) FsResult.Ok(entry.copy(size = entry.size?.plus(1))) else found
    }

    override suspend fun rename(
        path: FsPath,
        newName: String,
    ): FsResult<Entry> {
        beforeRename?.also { beforeRename = null }?.invoke()
        return inner.rename(path, newName)
    }

    override fun list(dir: FsPath): Flow<FsResult<List<Entry>>> =
        listError?.takeIf { it.first == dir }?.let { flowOf(FsResult.Err(it.second)) } ?: inner.list(dir)

    override suspend fun openRead(
        path: FsPath,
        offset: Long,
    ): FsResult<Source> {
        synchronized(readOffsets) { readOffsets += offset }
        onOpenRead?.invoke(path)?.let { return FsResult.Err(it) }
        return when (val opened = inner.openRead(path, offset)) {
            is FsResult.Err -> opened
            is FsResult.Ok -> FsResult.Ok(WatchedSource(opened.value, gate.also { gate = null }))
        }
    }

    override suspend fun openWrite(
        path: FsPath,
        mode: WriteMode,
        sizeHint: Long?,
    ): FsResult<Sink> {
        writeModes += mode
        return when (val opened = inner.openWrite(path, mode, sizeHint.takeUnless { claimsFreeSpace })) {
            is FsResult.Err -> {
                opened
            }

            is FsResult.Ok -> {
                if (dropWrites > 0) {
                    dropWrites--
                    FsResult.Ok(DroppingSink(opened.value))
                } else {
                    FsResult.Ok(FlushWatchingSink(opened.value))
                }
            }
        }
    }

    override suspend fun openRandomAccess(path: FsPath): FsResult<SeekableSource> =
        randomAccessError?.let { FsResult.Err(it) }
            ?: inner.openRandomAccess(path).andThen {
                afterRandomAccess?.also { afterRandomAccess = null }?.invoke()
                sourcesOpen.incrementAndGet()
                FsResult.Ok(PullableSource(it))
            }

    private inner class PullableSource(
        private val source: SeekableSource,
    ) : SeekableSource by source {
        override fun read(into: ByteBuffer): Int = if (isPulled) throw IOException("pulled") else source.read(into)

        override fun close() {
            if (source.isOpen) sourcesOpen.decrementAndGet()
            source.close()
        }
    }

    private inner class WatchedSource(
        source: Source,
        private val gate: ReadGate?,
    ) : FilterInputStream(source) {
        private var total = 0L

        override fun read(
            b: ByteArray,
            off: Int,
            len: Int,
        ): Int {
            gate?.let { if (total >= it.after) it.hold() }
            val read = super.read(b, off, len)
            if (read > 0) {
                if (total == 0L) afterFirstRead?.also { afterFirstRead = null }?.invoke()
                total += read
            }
            return read
        }
    }

    private inner class FlushWatchingSink(
        sink: Sink,
    ) : FilterOutputStream(sink) {
        private var written = 0L

        override fun write(
            b: ByteArray,
            off: Int,
            len: Int,
        ) {
            out.write(b, off, len)
            written += len
        }

        override fun flush() {
            beforeFlush?.invoke()
            out.flush()
            flushedBytes.set(written)
        }
    }

    /** Loses the last byte of every write, as a sink that drops data would. */
    private class DroppingSink(
        sink: Sink,
    ) : FilterOutputStream(sink) {
        override fun write(
            b: ByteArray,
            off: Int,
            len: Int,
        ) {
            out.write(b, off, (len - 1).coerceAtLeast(0))
        }
    }
}

/** A `stat` held in place: [reached] completes once it is held, and completing [released] lets it go. */
internal class StatHold {
    val reached = CompletableDeferred<Unit>()
    val released = CompletableDeferred<Unit>()
}

/** Holds a source's read once [after] bytes were read, until [release]. */
internal class ReadGate(
    val after: Long,
) {
    private val latch = CountDownLatch(1)
    val reached = CompletableDeferred<Unit>()

    fun hold() {
        reached.complete(Unit)
        latch.await(TIMEOUT_S, TimeUnit.SECONDS)
    }

    fun release() = latch.countDown()

    private companion object {
        const val TIMEOUT_S = 10L
    }
}
