package io.github.ctorres345.hemisphere.core.jobs.trash

import io.github.ctorres345.hemisphere.core.fs.FileSystemProvider
import io.github.ctorres345.hemisphere.core.fs.VolumeRepository
import io.github.ctorres345.hemisphere.core.fs.WriteMode
import io.github.ctorres345.hemisphere.core.jobs.InternalEntries
import io.github.ctorres345.hemisphere.core.jobs.JobContext
import io.github.ctorres345.hemisphere.core.jobs.JobCursor
import io.github.ctorres345.hemisphere.core.jobs.JobFailedException
import io.github.ctorres345.hemisphere.core.jobs.JobRecord
import io.github.ctorres345.hemisphere.core.jobs.JobRunner
import io.github.ctorres345.hemisphere.core.jobs.JobVolumes
import io.github.ctorres345.hemisphere.core.jobs.RecordType
import io.github.ctorres345.hemisphere.core.jobs.VolumeLocks
import io.github.ctorres345.hemisphere.core.jobs.db.StateDatabase
import io.github.ctorres345.hemisphere.core.jobs.db.TrashIndexEntity
import io.github.ctorres345.hemisphere.core.jobs.describe
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.JobProgress
import io.github.ctorres345.hemisphere.core.model.JobRequest
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.model.encode
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.security.SecureRandom
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import javax.inject.Inject

/**
 * Sends each root to its volume's Trash (architecture §5): write `info/<id>.trashinfo`, make
 * `files/<id>/`, then move the entry into it, all under the volume's job lock, so the mount scan
 * never sees an item half done. The id is saved in the cursor before the info file is written, so
 * a job stopped between steps still claims it. An item whose info file cannot be written fails and
 * stays where it was; a failed later step takes back what this item made. Never a permanent delete.
 * Each trashed entry gets an Undo step: its original path, with the id as detail.
 */
internal class TrashJobRunner(
    private val volumes: VolumeRepository,
    private val locks: VolumeLocks,
    private val support: TrashSupport,
    database: StateDatabase,
    private val now: () -> LocalDateTime,
    private val newId: () -> String,
) : JobRunner {
    @Inject
    constructor(
        volumes: VolumeRepository,
        locks: VolumeLocks,
        support: TrashSupport,
        database: StateDatabase,
    ) : this(volumes, locks, support, database, LocalDateTime::now, ::randomId)

    private val index = database.trash()

    override suspend fun run(job: JobContext) {
        val folders = mutableMapOf<VolumeId, TrashFolder?>()
        val roots = job.request.roots
        val start = job.cursor.lastItem?.toIntOrNull() ?: 0
        var progress = job.savedProgress.copy(itemsTotal = roots.size.toLong())
        val jobVolumes = JobVolumes(volumes, job.request)
        var trashed = 0
        var firstError: FsError? = null
        for (index in start until roots.size) {
            val root = roots[index]
            job.progress(progress, root)
            val pending = job.cursor.tempPath.takeIf { index == start }
            val result = trashOne(Item(job, index, root, progress), pending, folders)
            if (result is FsResult.Err) jobVolumes.pauseIfGone(result.error)
            progress = progress.copy(itemsDone = progress.itemsDone + 1)
            val records =
                when (result) {
                    is FsResult.Ok -> listOf(JobRecord(RecordType.UndoStep, root, result.value)).also { trashed++ }
                    is FsResult.Err -> listOf(JobRecord(RecordType.Failure, root, describe(result.error)))
                }
            if (result is FsResult.Err && firstError == null) firstError = result.error
            job.itemFinished(JobCursor(lastItem = (index + 1).toString()), progress, records)
        }
        val error = firstError
        if (trashed == 0 && error != null && start == 0) {
            throw JobFailedException("Nothing could be moved to Trash: ${describe(error)}")
        }
    }

    /** A cancelled job's half-done item: whatever it made is taken back, unless its entry is already in Trash. */
    override suspend fun discard(
        request: JobRequest,
        cursor: JobCursor,
    ) {
        val info = cursor.tempPath
        val id = info?.let(::idOf)
        val trash = info?.let { support.existingFor(it.volume) }
        if (id != null && trash != null) {
            locks.withVolumes(setOf(info.volume)) {
                // A cancel that lands as the move returns leaves the entry trashed: index it.
                val kept = !trash.takeBack(id)
                val read = if (kept) trash.provider.readInfo(info)?.getOrNull() else null
                if (read != null) index.upsert(listOf(trashRow(trash.root, id, read)))
            }
        }
    }

    /** Trashes [root]; the id on success. [pending] is the info file an earlier run of this item saved. */
    private suspend fun trashOne(
        item: Item,
        pending: FsPath?,
        folders: MutableMap<VolumeId, TrashFolder?>,
    ): FsResult<String> {
        val root = item.root
        val trash =
            if (root.isRootOrTrash()) {
                null
            } else {
                volumes.awaitVolume(root.volume)
                folders.getOrPut(root.volume) { support.folderFor(root.volume) }
            }
        return if (trash == null) {
            FsResult.Err(FsError.Unsupported)
        } else {
            locks.withVolumes(setOf(root.volume)) {
                val earlier = pending?.let(::idOf)?.let { trash.settle(it, root) }
                earlier ?: trash.trash(item)
            }
        }
    }

    /**
     * An earlier run of this item stopped between its steps: when the entry is already in its id
     * folder, the item is done; when it is surely not, what it made is taken back and the item
     * starts again (`null`). On any doubt (an I/O error, an id folder that holds something else)
     * the item fails and its files stay for the mount scan.
     */
    private suspend fun TrashFolder.settle(
        id: String,
        root: FsPath,
    ): FsResult<String>? =
        when (val moved = provider.stat(idFolder(id).child(root.name.orEmpty()))) {
            is FsResult.Ok -> {
                val deletedAt = provider.readInfo(infoFile(id))?.getOrNull()?.deletedAt ?: now()
                FsResult.Ok(id).also { remember(id, root, deletedAt) }
            }

            is FsResult.Err -> {
                when {
                    moved.error != FsError.NotFound -> moved
                    takeBack(id) -> null
                    else -> FsResult.Err(FsError.Io("the Trash id folder is not empty"))
                }
            }
        }

    private suspend fun TrashFolder.trash(item: Item): FsResult<String> {
        val root = item.root
        val id = freeId() ?: return FsResult.Err(FsError.Io("no free id"))
        item.job.checkpoint(JobCursor(lastItem = item.index.toString(), tempPath = infoFile(id)), item.progress)
        val deletedAt = now().truncatedTo(ChronoUnit.SECONDS)
        val info = TrashInfo(root.segments, deletedAt).text().toByteArray(Charsets.UTF_8)
        val written = provider.writeNew(infoFile(id), info)
        val moved = if (written is FsResult.Err) written else moveInto(id, root)
        // A failed move may still have left the entry in its id folder: then it is trashed. When
        // the folder cannot be read, its files stay for the mount scan.
        val held = if (moved is FsResult.Err) provider.entries(idFolder(id)) else null
        return when {
            moved !is FsResult.Err || held?.isNotEmpty() == true -> {
                FsResult
                    .Ok(
                        id,
                    ).also { remember(id, root, deletedAt) }
            }

            held == null -> {
                moved
            }

            else -> {
                moved.also { takeBack(id) }
            }
        }
    }

    private suspend fun TrashFolder.moveInto(
        id: String,
        root: FsPath,
    ): FsResult<Unit> =
        when (val folder = provider.createDirectory(idFolder(id))) {
            is FsResult.Err -> {
                folder
            }

            is FsResult.Ok -> {
                when (val moved = provider.move(root, idFolder(id).child(root.name.orEmpty()))) {
                    is FsResult.Err -> moved
                    is FsResult.Ok -> FsResult.Ok(Unit)
                }
            }
        }

    /** A new id no info file or id folder uses yet; `null` when [ID_TRIES] ids are all taken. */
    private suspend fun TrashFolder.freeId(): String? =
        generateSequence { newId() }
            .take(ID_TRIES)
            .firstOrNull { id ->
                provider.stat(infoFile(id)).isNotFound() && provider.stat(idFolder(id)).isNotFound()
            }

    private suspend fun TrashFolder.remember(
        id: String,
        root: FsPath,
        at: LocalDateTime,
    ) {
        index.upsert(listOf(trashRow(this.root, id, TrashInfo(root.segments, at))))
    }

    private companion object {
        const val ID_TRIES = 8
    }
}

/** The id an info file path names, or `null` when it names none. */
internal fun idOf(info: FsPath): String? =
    info.name
        ?.takeIf { it.endsWith(TrashInfo.EXTENSION) }
        ?.removeSuffix(TrashInfo.EXTENSION)
        ?.takeIf { ID_SHAPE.matches(it) }

/** The ids this app makes; a name from a card that does not fit (`..`, `.`) is never an id. */
private val ID_SHAPE = Regex("[a-z0-9]{12}")

/**
 * The parsed info file: `null` inside when it is not one this app can read (or over [MAX_INFO_BYTES],
 * as a card from elsewhere may hold anything); `null` itself on an I/O error, so the scan tries again.
 */
internal suspend fun FileSystemProvider.readInfo(path: FsPath): Result<TrashInfo?>? =
    when (val source = openRead(path)) {
        is FsResult.Err -> {
            null
        }

        is FsResult.Ok -> {
            try {
                val bytes = source.value.use { it.readUpTo(MAX_INFO_BYTES + 1) }
                val text = bytes.takeIf { it.size <= MAX_INFO_BYTES }?.toString(Charsets.UTF_8)
                Result.success(text?.let(TrashInfo::parse))
            } catch (
                @Suppress("SwallowedException") e: IOException, // null: the scan tries again later
            ) {
                null
            }
        }
    }

private const val MAX_INFO_BYTES = 64 * 1024

/** At most [limit] bytes; `InputStream.readNBytes` needs API 33. */
private fun InputStream.readUpTo(limit: Int): ByteArray {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(minOf(limit, DEFAULT_BUFFER_SIZE))
    var read = 0
    while (out.size() < limit && read >= 0) {
        read = read(buffer, 0, minOf(buffer.size, limit - out.size()))
        if (read > 0) out.write(buffer, 0, read)
    }
    return out.toByteArray()
}

/** One item of a run; [progress] is saved with the item's claim. */
private class Item(
    val job: JobContext,
    val index: Int,
    val root: FsPath,
    val progress: JobProgress,
)

/**
 * The index row for trashed entry [id]. The original path is built from the volume [root] and
 * the info file's names, never a provider ref, so the job and the mount scan write the same row.
 */
internal fun trashRow(
    root: FsPath,
    id: String,
    info: TrashInfo,
): TrashIndexEntity =
    TrashIndexEntity(
        volumeId = root.volume.value,
        trashName = id,
        originalPath = info.path.fold(root) { path, segment -> path.child(segment) }.encode(),
        deletedAt =
            info.deletedAt
                .truncatedTo(ChronoUnit.SECONDS)
                .atZone(ZoneId.systemDefault())
                .toInstant()
                .toEpochMilli(),
    )

/**
 * Deletes an item's id folder and its info file, only when the folder is surely empty or missing;
 * `false` (nothing deleted) when it holds an entry or cannot be read, so a trashed entry never
 * loses its info file. SAF reports a children query it cannot make as `NotFound`, from `list`
 * and from `stat` alike, so neither is trusted alone: the folder is missing only when a listing
 * of `files/` succeeds without it, and empty only when its own listing succeeds empty.
 */
internal suspend fun TrashFolder.takeBack(id: String): Boolean {
    val present = provider.entries(files, missingIsEmpty = false)?.any { it.name == id }
    val empty =
        when (present) {
            null -> false
            false -> true
            true -> provider.entries(idFolder(id), missingIsEmpty = false)?.isEmpty() == true
        }
    if (empty) {
        if (present == true) provider.delete(idFolder(id))
        provider.delete(infoFile(id))
    }
    return empty
}

/** Everything in [folder]; empty when it is missing (unless not [missingIsEmpty]), `null` on another error. */
internal suspend fun FileSystemProvider.entries(
    folder: FsPath,
    missingIsEmpty: Boolean = true,
): List<Entry>? {
    val entries = mutableListOf<Entry>()
    var failed = false
    list(folder).collect { batch ->
        when (batch) {
            is FsResult.Ok -> entries += batch.value
            is FsResult.Err -> if (batch.error != FsError.NotFound || !missingIsEmpty) failed = true
        }
    }
    return entries.takeUnless { failed }
}

/** The volume root and the app's own Trash folder (and anything in it) are never trashed or deleted by a job. */
internal fun FsPath.isRootOrTrash(): Boolean =
    segments.firstOrNull()?.equals(InternalEntries.TRASH_FOLDER, ignoreCase = true) ?: true

internal fun FsResult<*>.isNotFound(): Boolean = this is FsResult.Err && error == FsError.NotFound

/** Writes [bytes] to a new file at [path]; `AlreadyExists` when taken. */
internal suspend fun FileSystemProvider.writeNew(
    path: FsPath,
    bytes: ByteArray,
): FsResult<Unit> =
    when (val sink = openWrite(path, WriteMode.Create, bytes.size.toLong())) {
        is FsResult.Err -> {
            sink
        }

        is FsResult.Ok -> {
            try {
                sink.value.use { it.write(bytes) }
                FsResult.Ok(Unit)
            } catch (e: IOException) {
                FsResult.Err(FsError.Io(e.message ?: "write failed"))
            }
        }
    }

private val random = SecureRandom()
private const val ID_ALPHABET = "abcdefghijklmnopqrstuvwxyz0123456789"
private const val ID_LENGTH = 12

/** A random 12-character id of lowercase letters and digits, so it never folds on a case-insensitive volume. */
internal fun randomId(): String = String(CharArray(ID_LENGTH) { ID_ALPHABET[random.nextInt(ID_ALPHABET.length)] })
