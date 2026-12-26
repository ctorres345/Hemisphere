package io.github.ctorres345.hemisphere.core.jobs.undo

import io.github.ctorres345.hemisphere.core.archive.allArchives
import io.github.ctorres345.hemisphere.core.fs.RandomAccessOpener
import io.github.ctorres345.hemisphere.core.fs.testing.FakeVolumeRepository
import io.github.ctorres345.hemisphere.core.fs.testing.InMemoryProvider
import io.github.ctorres345.hemisphere.core.fs.testing.MemoryScratchSpace
import io.github.ctorres345.hemisphere.core.jobs.InternalEntries
import io.github.ctorres345.hemisphere.core.jobs.JobsTestKit
import io.github.ctorres345.hemisphere.core.jobs.RoomJobQueue
import io.github.ctorres345.hemisphere.core.jobs.answer
import io.github.ctorres345.hemisphere.core.jobs.archiveOpener
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyJobRunner
import io.github.ctorres345.hemisphere.core.jobs.copy.CopySizes
import io.github.ctorres345.hemisphere.core.jobs.copy.TestProvider
import io.github.ctorres345.hemisphere.core.jobs.extract.ExtractJobRunner
import io.github.ctorres345.hemisphere.core.jobs.id
import io.github.ctorres345.hemisphere.core.jobs.move.MoveJobRunner
import io.github.ctorres345.hemisphere.core.jobs.rename.CreateEntryJobRunner
import io.github.ctorres345.hemisphere.core.jobs.rename.RenameJobRunner
import io.github.ctorres345.hemisphere.core.jobs.trash.RestoreJobRunner
import io.github.ctorres345.hemisphere.core.jobs.trash.TrashJobRunner
import io.github.ctorres345.hemisphere.core.jobs.trash.TrashRetention
import io.github.ctorres345.hemisphere.core.jobs.trash.TrashSupport
import io.github.ctorres345.hemisphere.core.model.ConflictChoice
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.JobId
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobRequest
import io.github.ctorres345.hemisphere.core.model.JobState
import io.github.ctorres345.hemisphere.core.model.JobStatus
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.model.VolumeLimits
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout
import java.time.Instant
import java.time.LocalDateTime

/**
 * Every undoable job and its reverse over two volumes, internal storage and an SD card, held by one
 * [InMemoryProvider] seen through [TestProvider], behind a real queue on an in-memory `state.db`.
 */
internal class UndoTestKit(
    caseInsensitive: Boolean = false,
    idAddressed: Boolean = false,
) {
    private val scratch = MemoryScratchSpace()
    val memory = InMemoryProvider(clock = { NOW }, caseInsensitive = caseInsensitive, idAddressed = idAddressed)
    val provider = TestProvider(memory)
    val internal: FsPath = FsPath.root(VolumeId("internal"), caseInsensitive, idAddressed)
    val sd: FsPath = FsPath.root(VolumeId("sd"), caseInsensitive, idAddressed)
    val jobs = JobsTestKit()
    private val limits = if (caseInsensitive) VolumeLimits.EXFAT else VolumeLimits.NONE
    val volumes =
        FakeVolumeRepository(provider, internal, limits).also {
            it.mount(Volume(sd.volume, "SD card", Volume.Kind.SdCard, limits, provider.capabilities), provider)
        }
    private val support = TrashSupport(volumes)
    private val oldFiles = jobs.oldFiles(volumes)
    private val trash = UndoTrash(jobs.locks, support, jobs.database.trash())
    private val sizes = CopySizes(CHUNK, CHECKPOINT)

    /** Made on first use, so rows saved before it are loaded as an earlier run left them. */
    val queue: RoomJobQueue by lazy { newQueue() }

    /** A queue over the same saved jobs, as after the app was killed. */
    fun newQueue(): RoomJobQueue =
        jobs.queue(
            mapOf(
                JobKind.Trash to TrashJobRunner(volumes, jobs.locks, support, jobs.database),
                JobKind.Move to MoveJobRunner(volumes, oldFiles, Dispatchers.IO, CHUNK, CHECKPOINT),
                JobKind.Copy to CopyJobRunner(volumes, oldFiles, archiveOpener(), Dispatchers.IO, CHUNK, CHECKPOINT),
                JobKind.Extract to
                    ExtractJobRunner(
                        volumes,
                        oldFiles,
                        archiveOpener(scratch),
                        Dispatchers.IO,
                        CopySizes(CHUNK, CHECKPOINT),
                    ),
                JobKind.Rename to RenameJobRunner(volumes, jobs.locks, jobs.database),
                JobKind.CreateFolder to CreateEntryJobRunner(volumes),
                JobKind.CreateFile to CreateEntryJobRunner(volumes),
                JobKind.Restore to RestoreJobRunner(volumes, jobs.locks, support, oldFiles, jobs.database),
                JobKind.Undo to UndoJobRunner(volumes, trash, oldFiles, jobs.database, Dispatchers.IO, sizes),
                JobKind.UndoNewFile to UndoNewFileJobRunner(volumes),
                JobKind.UndoNewFolder to UndoNewFolderJobRunner(volumes, trash),
            ),
            volumes = volumes,
        )

    suspend fun enqueue(request: JobRequest): JobId = queue.enqueue(request).id()

    /** Runs [request] to its end, which must be Done; [answer] is given to all its conflicts. */
    suspend fun run(
        request: JobRequest,
        answer: ConflictChoice? = null,
    ): JobId {
        val id = enqueue(request)
        answer?.let { queue.answer(id, it, applyToAll = true) }
        val end = awaitEnd(id)
        check(end.status == JobStatus.Done) { "ended $end" }
        return id
    }

    /** Undoes [job] and returns how the reverse job ended. */
    suspend fun undo(job: JobId): JobState = awaitEnd(checkNotNull(queue.undo(job)) { "nothing to undo" }.id())

    suspend fun awaitEnd(
        id: JobId,
        on: RoomJobQueue = queue,
    ): JobState =
        withTimeout(TIMEOUT_MS) {
            on.observe().first { list -> list.any { it.id == id && it.status.isFinished } }.first { it.id == id }
        }

    /** Every folder (`null`) and file (its text) on both volumes, without the app's own Trash folder. */
    suspend fun tree(): Map<String, String?> {
        val found = sortedMapOf<String, String?>()
        listOf(internal, sd).forEach { collect(it, found) }
        return found
    }

    private suspend fun collect(
        folder: FsPath,
        found: MutableMap<String, String?>,
    ) {
        val entries = mutableListOf<Entry>()
        memory.list(folder).collect { batch -> (batch as? FsResult.Ok)?.let { entries += it.value } }
        for (entry in entries.filter { it.name != InternalEntries.TRASH_FOLDER }) {
            val path = folder.child(entry.name)
            val isFolder = entry.kind == Entry.Kind.Folder
            found[path.toString()] = if (isFolder) null else memory.bytesOf(path)?.toString(Charsets.UTF_8)
            if (isFolder) collect(path, found)
        }
    }

    fun file(
        path: FsPath,
        text: String,
        modified: Instant = OLD,
    ) = memory.putFile(path, text.toByteArray(), modified)

    /** The Trash index rows of every volume. */
    suspend fun trashed(): Int =
        listOf(internal, sd).sumOf {
            jobs.database
                .trash()
                .onVolume(it.volume.value)
                .size
        }

    /** Restores everything in the SD card's Trash, as from the Trash screen. */
    suspend fun restoreAll() {
        val items = sd.child(InternalEntries.TRASH_FOLDER).child("files")
        run(JobRequest(JobKind.Restore, trashIds().map(items::child)))
    }

    /** Runs the clean-up of old Trash items as if a month had passed; the ids it deleted. */
    suspend fun clearTrashAfterAMonth(): Set<String> {
        val before = trashIds()
        val nextMonth = LocalDateTime.now().plusDays(31)
        TrashRetention(jobs.database, support, jobs.locks, { 30 }) { nextMonth }.onMount(sd.volume)
        return before - trashIds()
    }

    private suspend fun trashIds(): Set<String> =
        jobs.database
            .trash()
            .onVolume(sd.volume.value)
            .mapTo(mutableSetOf()) { it.trashName }

    fun close() = jobs.close()

    companion object {
        const val CHUNK = 4
        const val CHECKPOINT = 8L
        const val TIMEOUT_MS = 10_000L
        val NOW: Instant = Instant.parse("2026-12-22T00:00:00Z")
        val OLD: Instant = Instant.parse("2020-01-02T03:04:05Z")

        fun trash(vararg roots: FsPath) = JobRequest(JobKind.Trash, roots.toList())

        fun move(
            to: FsPath,
            vararg roots: FsPath,
        ) = JobRequest(JobKind.Move, roots.toList(), to)

        fun copy(
            to: FsPath,
            vararg roots: FsPath,
        ) = JobRequest(JobKind.Copy, roots.toList(), to)

        fun rename(
            entry: FsPath,
            newName: String,
        ) = JobRequest(JobKind.Rename, listOf(entry), newName = newName)

        fun newFolder(folder: FsPath) = JobRequest(JobKind.CreateFolder, listOf(folder))

        fun newFile(file: FsPath) = JobRequest(JobKind.CreateFile, listOf(file))
    }
}
