package io.github.ctorres345.hemisphere.core.jobs.move

import io.github.ctorres345.hemisphere.core.fs.testing.FakeVolumeRepository
import io.github.ctorres345.hemisphere.core.fs.testing.InMemoryProvider
import io.github.ctorres345.hemisphere.core.jobs.JobCursor
import io.github.ctorres345.hemisphere.core.jobs.JobsTestKit
import io.github.ctorres345.hemisphere.core.jobs.RecordType
import io.github.ctorres345.hemisphere.core.jobs.RoomJobQueue
import io.github.ctorres345.hemisphere.core.jobs.answer
import io.github.ctorres345.hemisphere.core.jobs.awaitStatus
import io.github.ctorres345.hemisphere.core.jobs.copy.TestProvider
import io.github.ctorres345.hemisphere.core.jobs.db.RecordEntity
import io.github.ctorres345.hemisphere.core.jobs.id
import io.github.ctorres345.hemisphere.core.model.ConflictChoice
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.JobId
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobRequest
import io.github.ctorres345.hemisphere.core.model.JobStatus
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.model.encode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout
import java.time.Instant

/**
 * A move runner over two volumes, internal storage ([internal]) and an SD card ([sd]), both held by
 * one [InMemoryProvider] seen through [TestProvider], behind a real queue on an in-memory `state.db`.
 * Chunks are [CHUNK] bytes and a checkpoint lands every [CHECKPOINT] bytes.
 */
internal class MoveTestKit {
    val memory = InMemoryProvider(clock = { NOW })
    val provider = TestProvider(memory)
    val jobs = JobsTestKit()
    val volumes =
        FakeVolumeRepository(provider, internal).also {
            it.mount(Volume(sd.volume, "SD card", Volume.Kind.SdCard), provider)
        }
    val runner = MoveJobRunner(volumes, jobs.oldFiles(volumes), Dispatchers.IO, CHUNK, CHECKPOINT)

    /** Made on first use, so rows saved before it are loaded as an earlier run left them. */
    val queue: RoomJobQueue by lazy { jobs.queue(mapOf(JobKind.Move to runner), volumes = volumes) }

    suspend fun enqueue(request: JobRequest): JobId = queue.enqueue(request).id()

    /**
     * Queues [request] and waits until it ends; returns its id and how it ended. [answer] is given to its
     * first conflict, for all of them.
     */
    suspend fun moveAndWait(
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

    suspend fun records(id: JobId): List<RecordEntity> = jobs.database.jobs().records(id.value)

    /** The Undo steps of [id] as (new path, old path) pairs. */
    suspend fun undoSteps(id: JobId): List<Pair<String, String?>> =
        records(id).filter { it.type == RecordType.UndoStep.name }.map { it.path to it.detail }

    /** The source folders [id] removed, as (removed folder, folder its files went to) pairs. */
    suspend fun removedFolders(id: JobId): List<Pair<String, String?>> =
        records(id).filter { it.type == RecordType.SourceFolderRemoved.name }.map { it.path to it.detail }

    /** Every name left in [folder] (none when it is gone), to check that no temp file stayed behind. */
    suspend fun names(folder: FsPath): List<String> {
        val names = mutableListOf<String>()
        memory.list(folder).collect { batch -> (batch as? FsResult.Ok)?.value?.forEach { names += it.name } }
        return names.sorted()
    }

    suspend fun entry(path: FsPath): Entry? = (memory.stat(path) as? FsResult.Ok)?.value

    /** Saves a paused move of [request] with [cursor], as a run that was killed would have left it. */
    suspend fun killed(
        request: JobRequest,
        cursor: JobCursor,
    ): JobId {
        val id = jobs.saved(request, JobStatus.Paused)
        jobs.database.openHelper.writableDatabase.execSQL(
            "UPDATE jobs SET cursor_last_item = ?, cursor_bytes = ?, temp_counter = ?, temp_path = ?, " +
                "cursor_item = ?, cursor_source_size = ?, cursor_source_modified = ?, cursor_rename_due = ?, " +
                "cursor_target = ?, cursor_replacing = ?, cursor_replaced = ? WHERE id = ?",
            arrayOf<Any?>(
                cursor.lastItem,
                cursor.bytesDone,
                cursor.tempCounter,
                cursor.tempPath?.encode(),
                cursor.currentItem,
                cursor.sourceSize,
                cursor.sourceModified,
                if (cursor.renameDue) 1 else 0,
                cursor.target?.encode(),
                cursor.replacing,
                if (cursor.replaced) 1 else 0,
                id.value,
            ),
        )
        return id
    }

    fun close() = jobs.close()

    companion object {
        const val CHUNK = 4
        const val CHECKPOINT = 8L
        const val TIMEOUT_MS = 10_000L
        val NOW: Instant = Instant.parse("2026-12-17T00:00:00Z")
        val OLD: Instant = Instant.parse("2020-01-02T03:04:05Z")
        val internal: FsPath = FsPath.root(VolumeId("internal"))
        val sd: FsPath = FsPath.root(VolumeId("sd"))

        fun bytes(
            size: Int,
            seed: Int = 1,
        ): ByteArray = ByteArray(size) { ((it * 7 + seed) % 251).toByte() }

        fun moveRequest(
            to: FsPath,
            vararg roots: FsPath,
        ) = JobRequest(JobKind.Move, roots.toList(), to)

        /** A Undo step as [MoveTestKit.undoSteps] lists it. */
        fun undo(
            new: FsPath,
            old: FsPath,
        ): Pair<String, String?> = new.encode() to old.encode()
    }
}
