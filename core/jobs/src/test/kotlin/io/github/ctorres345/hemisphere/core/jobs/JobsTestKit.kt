package io.github.ctorres345.hemisphere.core.jobs

import android.database.sqlite.SQLiteFullException
import androidx.room.Room
import io.github.ctorres345.hemisphere.core.archive.ArchiveOpener
import io.github.ctorres345.hemisphere.core.archive.ArchivePasswords
import io.github.ctorres345.hemisphere.core.archive.allArchives
import io.github.ctorres345.hemisphere.core.fs.FileSystemProvider
import io.github.ctorres345.hemisphere.core.fs.RandomAccessOpener
import io.github.ctorres345.hemisphere.core.fs.ScratchSpace
import io.github.ctorres345.hemisphere.core.fs.VolumeRepository
import io.github.ctorres345.hemisphere.core.fs.testing.InMemoryProvider
import io.github.ctorres345.hemisphere.core.fs.testing.MemoryScratchSpace
import io.github.ctorres345.hemisphere.core.jobs.conflict.OldFiles
import io.github.ctorres345.hemisphere.core.jobs.db.JobEntity
import io.github.ctorres345.hemisphere.core.jobs.db.JobsDao
import io.github.ctorres345.hemisphere.core.jobs.db.StateDatabase
import io.github.ctorres345.hemisphere.core.jobs.db.toEntity
import io.github.ctorres345.hemisphere.core.jobs.trash.TrashSupport
import io.github.ctorres345.hemisphere.core.model.ConflictChoice
import io.github.ctorres345.hemisphere.core.model.ConflictDetails
import io.github.ctorres345.hemisphere.core.model.EnqueueResult
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.JobConflict
import io.github.ctorres345.hemisphere.core.model.JobId
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobRequest
import io.github.ctorres345.hemisphere.core.model.JobState
import io.github.ctorres345.hemisphere.core.model.JobStatus
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.model.VolumeLimits
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.robolectric.RuntimeEnvironment
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.CoroutineContext

/** Builds queues over one in-memory `state.db`, with runners that wait for the test to release them. */
internal class JobsTestKit {
    val database: StateDatabase =
        Room
            .inMemoryDatabaseBuilder(
                RuntimeEnvironment.getApplication(),
                StateDatabase::class.java,
            ).build()
    val runner = GateRunner()

    /** The DAO every queue of this kit writes through; it fails writes on demand. */
    val dao = FailingDao(database.jobs())
    private val scopes = mutableListOf<CoroutineScope>()
    val locks = VolumeLocks()

    fun queue(
        runners: Map<JobKind, JobRunner> = JobKind.entries.associateWith { runner },
        volumes: VolumeRepository = EveryVolume,
        leftovers: LeftoverTemps = leftovers(volumes),
        context: CoroutineContext = Dispatchers.IO,
        clock: () -> Long = { 0L },
    ): RoomJobQueue {
        val scope = CoroutineScope(SupervisorJob() + context).also(scopes::add)
        return RoomJobQueue(database, runners, scope, clock, QueueCards(volumes, leftovers), dao)
    }

    fun leftovers(volumes: VolumeRepository) = LeftoverTemps(database, volumes, locks)

    /** Saves a row as an earlier run of the app left it. */
    suspend fun saved(
        request: JobRequest,
        status: JobStatus,
    ): JobId = JobId(database.jobs().insert(request.toEntity().copy(status = status.name)))

    /** What removes the file a Replace gives up, over [volumes]. */
    fun oldFiles(volumes: VolumeRepository) = OldFiles(volumes, VolumeLocks(), TrashSupport(volumes), database)

    suspend fun row(id: JobId): JobEntity = checkNotNull(database.jobs().byId(id.value))

    fun close() {
        scopes.forEach { it.cancel() }
    }
}

/**
 * Passes every call to the real DAO, except that status and progress writes throw
 * [SQLiteFullException] while [failStatus] or [failProgress] is set, and so does cursor save number
 * [failCursorSave], as on a full disk.
 */
internal class FailingDao(
    private val real: JobsDao,
) : JobsDao by real {
    @Volatile var failStatus = false

    @Volatile var failProgress = false

    /** The cursor save with this number (counting from 1) throws, once. */
    @Volatile var failCursorSave = 0

    /** Runs when a new job's row is written, before its transaction ends. */
    @Volatile var onInsert: suspend () -> Unit = {}

    private val cursorSaves = AtomicInteger()

    /** How many status writes were tried, failed ones included. */
    val statusWrites = AtomicInteger()

    override suspend fun insert(job: JobEntity): Long = real.insert(job).also { onInsert() }

    override suspend fun setStatus(
        id: Long,
        status: String,
        error: String?,
    ) {
        statusWrites.incrementAndGet()
        if (failStatus) throw SQLiteFullException("database or disk is full")
        real.setStatus(id, status, error)
    }

    override suspend fun saveProgress(
        id: Long,
        itemsDone: Long,
        itemsTotal: Long?,
        bytesDone: Long,
        bytesTotal: Long?,
        currentItem: String?,
    ) {
        if (failProgress) throw SQLiteFullException("database or disk is full")
        real.saveProgress(id, itemsDone, itemsTotal, bytesDone, bytesTotal, currentItem)
    }

    @Suppress("LongParameterList") // Overrides the DAO's one-parameter-per-column UPDATE.
    override suspend fun saveCursor(
        id: Long,
        lastItem: String?,
        bytes: Long,
        tempCounter: Long,
        tempPath: String?,
        item: String?,
        sourceSize: Long?,
        sourceModified: Long?,
        renameDue: Boolean,
        target: String?,
        replacing: String?,
        replaced: Boolean,
    ): Int {
        if (cursorSaves.incrementAndGet() == failCursorSave) throw SQLiteFullException("database or disk is full")
        return real.saveCursor(
            id,
            lastItem,
            bytes,
            tempCounter,
            tempPath,
            item,
            sourceSize,
            sourceModified,
            renameDue,
            target,
            replacing,
            replaced,
        )
    }
}

/** Every volume id is mounted, for tests whose runners touch no files. */
internal object EveryVolume : VolumeRepository {
    private val provider = InMemoryProvider()

    override fun homeFolder(): FsPath = FsPath.root(VolumeId("v"))

    override fun providerFor(volume: VolumeId): FsResult<FileSystemProvider> = FsResult.Ok(provider)

    override fun observeVolumes(): Flow<List<Volume>> = MutableStateFlow(emptyList())

    override fun limitsFor(volume: VolumeId): FsResult<VolumeLimits> = FsResult.Ok(VolumeLimits.NONE)
}

/** A runner that reports each start and then waits until [release] (or forever). */
internal class GateRunner : JobRunner {
    val started = Channel<JobId>(Channel.UNLIMITED)
    private val gates = ConcurrentHashMap<JobId, CompletableDeferred<Unit>>()

    override suspend fun run(job: JobContext) {
        started.send(job.id)
        gate(job.id).await()
    }

    fun release(id: JobId) {
        gate(id).complete(Unit)
    }

    suspend fun awaitStart(): JobId = withTimeout(TIMEOUT_MS) { started.receive() }

    /** Whether no job starts within a short wait. */
    suspend fun noStart(): Boolean = withTimeoutOrNull(QUIET_MS) { started.receive() } == null

    private fun gate(id: JobId) = gates.getOrPut(id) { CompletableDeferred() }
}

internal suspend fun JobQueue.awaitStatus(
    id: JobId,
    status: JobStatus,
) = withTimeout(TIMEOUT_MS) { observe().first { list -> list.any { it.id == id && it.status == status } } }

/** Waits until job [id] asks about a taken name, answers it, and returns what was asked. */
internal suspend fun JobQueue.answer(
    id: JobId,
    choice: ConflictChoice,
    applyToAll: Boolean = false,
): ConflictDetails {
    val conflict = awaitConflict(id)
    check(resolve(id, conflict.id, choice, applyToAll)) { "$choice was not taken" }
    return conflict.details
}

/** Waits until job [id] asks about a taken name. */
internal suspend fun JobQueue.awaitConflict(id: JobId): JobConflict =
    withTimeout(TIMEOUT_MS) {
        observe()
            .mapNotNull { list -> list.firstOrNull { it.id == id && it.status == JobStatus.WaitingForConflict } }
            .mapNotNull { it.conflict }
            .first()
    }

internal fun JobQueue.statusOf(id: JobId): JobStatus? = observe().value.firstOrNull { it.id == id }?.status

/** The queue's one job, for tests that enqueue a single one. */
internal fun JobQueue.onlyJob(): JobState = observe().value.single()

internal fun EnqueueResult.id(): JobId =
    when (this) {
        is EnqueueResult.Accepted -> id
        EnqueueResult.InUse -> throw AssertionError("expected Accepted, was InUse")
    }

internal fun path(
    volume: String,
    vararg segments: String,
    caseInsensitive: Boolean = false,
) = FsPath(VolumeId(volume), segments.toList(), caseInsensitive = caseInsensitive)

internal fun copy(
    vararg roots: FsPath,
    to: FsPath,
) = JobRequest(JobKind.Copy, roots.toList(), to)

internal fun delete(vararg roots: FsPath) = JobRequest(JobKind.Delete, roots.toList())

private const val TIMEOUT_MS = 5_000L
private const val QUIET_MS = 300L

/** Polls [check] until it holds, for state that has no flow to wait on. */
internal suspend fun JobsTestKit.waitFor(check: suspend () -> Boolean) =
    withTimeout(TIMEOUT_MS) {
        while (!check()) delay(POLL_MS)
    }

private const val POLL_MS = 20L

/** Opens every kind of archive, for a runner. */
internal fun archiveOpener(
    scratch: ScratchSpace = MemoryScratchSpace(),
    passwords: ArchivePasswords = ArchivePasswords(),
) = ArchiveOpener(allArchives(scratch), RandomAccessOpener(scratch), passwords, Dispatchers.IO)
