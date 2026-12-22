package io.github.ctorres345.hemisphere.core.jobs.trash

import io.github.ctorres345.hemisphere.core.fs.FileSystemProvider
import io.github.ctorres345.hemisphere.core.fs.Sink
import io.github.ctorres345.hemisphere.core.fs.WriteMode
import io.github.ctorres345.hemisphere.core.fs.testing.FakeVolumeRepository
import io.github.ctorres345.hemisphere.core.fs.testing.InMemoryProvider
import io.github.ctorres345.hemisphere.core.jobs.JobsTestKit
import io.github.ctorres345.hemisphere.core.jobs.VolumeLocks
import io.github.ctorres345.hemisphere.core.jobs.conflict.OldFiles
import io.github.ctorres345.hemisphere.core.jobs.db.RecordEntity
import io.github.ctorres345.hemisphere.core.jobs.db.toEntity
import io.github.ctorres345.hemisphere.core.model.EnqueueResult
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.JobId
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobRequest
import io.github.ctorres345.hemisphere.core.model.JobStatus
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.model.VolumeLimits
import io.github.ctorres345.hemisphere.core.model.encode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import java.time.LocalDateTime
import java.util.concurrent.CopyOnWriteArrayList

/** Trash and delete runners over an [InMemoryProvider] seen through [WatchedProvider], behind a real queue. */
internal class TrashTestKit(
    caseInsensitive: Boolean = false,
    idAddressed: Boolean = false,
) {
    val memory = InMemoryProvider(idAddressed = idAddressed, caseInsensitive = caseInsensitive)
    val provider = WatchedProvider(memory)
    val root: FsPath = FsPath.root(FakeVolumeRepository.TEST_VOLUME, caseInsensitive, idAddressed)
    val volumes = FakeVolumeRepository(provider, root, if (caseInsensitive) VolumeLimits.EXFAT else VolumeLimits.NONE)
    val locks = VolumeLocks()
    val jobs = JobsTestKit()
    val support = TrashSupport(volumes)
    private val ids = ArrayDeque(listOf("aaaaaaaaaaa1", "aaaaaaaaaaa2", "aaaaaaaaaaa3", "aaaaaaaaaaa4"))
    val trashRunner = TrashJobRunner(volumes, locks, support, jobs.database, { NOW }) { ids.removeFirst() }
    val scan = TrashScan(jobs.database, support, locks)

    val restoreRunner =
        RestoreJobRunner(volumes, locks, support, OldFiles(volumes, locks, support, jobs.database), jobs.database)
    val deleteRunner = DeleteFromTrashJobRunner(volumes, locks, support, jobs.database)
    val repository = RoomTrashRepository(volumes, jobs.database, Dispatchers.IO)

    val queue by lazy {
        jobs.queue(
            runners =
                JobKind.entries.associateWith { jobs.runner } +
                    mapOf(
                        JobKind.Trash to trashRunner,
                        JobKind.Delete to PermanentDeleteJobRunner(volumes, locks),
                        JobKind.Restore to restoreRunner,
                        JobKind.DeleteFromTrash to deleteRunner,
                    ),
        )
    }

    val trash = TrashFolder(provider, root)

    suspend fun file(
        path: FsPath,
        text: String = "x",
    ) {
        (memory.openWrite(path, WriteMode.Create) as FsResult.Ok).value.use { it.write(text.toByteArray()) }
    }

    suspend fun folder(path: FsPath) {
        memory.createDirectory(path)
    }

    /** Puts an item in Trash as an earlier run of the app left it, with [info] as its info file's text. */
    suspend fun trashed(
        id: String,
        name: String,
        info: String,
        text: String = "x",
    ) {
        support.hasTrash(root.volume)
        file(trash.infoFile(id), info)
        folder(trash.idFolder(id))
        file(trash.idFolder(id).child(name), text)
    }

    /** As the other [trashed], deleted from [path] at [deletedAt]. */
    suspend fun trashed(
        id: String,
        vararg path: String,
        deletedAt: LocalDateTime = NOW,
        text: String = "x",
    ) = trashed(id, path.last(), TrashInfo(path.toList(), deletedAt).text(), text)

    suspend fun run(request: JobRequest): JobStatus {
        val id = (queue.enqueue(request) as EnqueueResult.Accepted).id
        return awaitEnd(id)
    }

    suspend fun awaitEnd(id: JobId): JobStatus =
        withTimeout(TIMEOUT_MS) {
            queue
                .observe()
                .first { list -> list.any { it.id == id && it.status.isFinished } }
                .first { it.id == id }
                .status
        }

    suspend fun lastJobRecords(): List<RecordEntity> =
        jobs.database
            .jobs()
            .all()
            .last()
            .let { jobs.database.jobs().records(it.id) }

    /** Saves an unfinished Trash job whose cursor claims [info], as a job stopped between its steps leaves it. */
    suspend fun claimingJob(info: FsPath) {
        jobs.database.jobs().insert(
            JobRequest(
                JobKind.Trash,
                listOf(root.child("x")),
            ).toEntity().copy(status = JobStatus.Paused.name, tempPath = info.encode()),
        )
    }

    /** Saves a Trash job of [roots] stopped on its first item after claiming [info], then resumes it. */
    suspend fun resumeStopped(
        roots: List<FsPath>,
        info: FsPath,
    ): JobStatus {
        val id =
            jobs.database.jobs().insert(
                JobRequest(JobKind.Trash, roots)
                    .toEntity()
                    .copy(status = JobStatus.Paused.name, cursorLastItem = "0", tempPath = info.encode()),
            )
        queue.resume(JobId(id))
        return awaitEnd(JobId(id))
    }

    /** Trash holds these items and no other, each with its info file. */
    suspend fun assertInTrash(vararg ids: String) {
        assertEquals(ids.toList(), names(trash.files))
        assertEquals(ids.map { it + TrashInfo.EXTENSION }, names(trash.info))
    }

    suspend fun exists(path: FsPath): Boolean = memory.stat(path) is FsResult.Ok

    suspend fun text(path: FsPath): String = (memory.openRead(path) as FsResult.Ok).value.use { String(it.readBytes()) }

    suspend fun names(folder: FsPath): List<String> {
        val names = mutableListOf<String>()
        memory.list(folder).collect { batch -> (batch as? FsResult.Ok)?.value?.forEach { names += it.name } }
        return names.sorted()
    }

    fun close() = jobs.close()

    companion object {
        val NOW: LocalDateTime = LocalDateTime.of(2026, 12, 17, 8, 30, 5)
        const val TIMEOUT_MS = 10_000L
    }
}

/** Passes calls on, logs the changing ones in order, and fails the ones a test asks it to. */
internal class WatchedProvider(
    private val inner: InMemoryProvider,
) : FileSystemProvider by inner {
    val log = CopyOnWriteArrayList<String>()

    /** Writes to a path whose name ends with this fail with `Io`. */
    @Volatile var failWritesEndingWith: String? = null

    @Volatile var failMoves = false

    val links = CopyOnWriteArrayList<FsPath>()

    override suspend fun isLink(path: FsPath): Boolean = path in links

    /** The move happens, then reports an error, as a SAF move whose rename and undo both fail. */
    @Volatile var failAfterMove = false

    /** The entry is renamed in its folder and `move` fails, as a SAF move whose second step and undo both fail. */
    @Volatile var failAfterRename = false

    @Volatile var onRename: suspend () -> Unit = {}

    @Volatile var failCreateDirectory = false

    /** Listing this folder fails with `NotFound`, as SAF reports a children query it cannot make. */
    @Volatile var listNotFound: FsPath? = null

    override fun list(path: FsPath): Flow<FsResult<List<Entry>>> =
        if (path == listNotFound) flowOf(FsResult.Err(FsError.NotFound)) else inner.list(path)

    /** `stat` of this path fails with `NotFound`, as a SAF lookup whose parent query fails. */
    @Volatile var statNotFound: FsPath? = null

    override suspend fun stat(path: FsPath): FsResult<Entry> =
        if (path ==
            statNotFound
        ) {
            FsResult.Err(FsError.NotFound)
        } else {
            inner.stat(path)
        }

    override suspend fun openWrite(
        path: FsPath,
        mode: WriteMode,
        sizeHint: Long?,
    ): FsResult<Sink> {
        log += "write ${path.segments.joinToString("/")}"
        val fail = failWritesEndingWith
        if (fail != null && path.name.orEmpty().endsWith(fail)) return FsResult.Err(FsError.Io("injected"))
        return inner.openWrite(path, mode, sizeHint)
    }

    override suspend fun createDirectory(path: FsPath): FsResult<Entry> {
        log += "mkdir ${path.segments.joinToString("/")}"
        if (failCreateDirectory) return FsResult.Err(FsError.ReadOnly)
        return inner.createDirectory(path)
    }

    override suspend fun move(
        from: FsPath,
        to: FsPath,
    ): FsResult<Entry> {
        log += "move ${from.segments.joinToString("/")} -> ${to.segments.joinToString("/")}"
        return when {
            failMoves -> {
                FsResult.Err(FsError.Io("injected"))
            }

            failAfterRename -> {
                inner.rename(from, checkNotNull(to.name))
                onRename()
                FsResult.Err(FsError.Io("injected after the rename"))
            }

            else -> {
                val moved = inner.move(from, to)
                if (failAfterMove) FsResult.Err(FsError.Io("injected after the move")) else moved
            }
        }
    }

    override suspend fun delete(path: FsPath): FsResult<Unit> {
        log += "delete ${path.segments.joinToString("/")}"
        return inner.delete(path)
    }
}
