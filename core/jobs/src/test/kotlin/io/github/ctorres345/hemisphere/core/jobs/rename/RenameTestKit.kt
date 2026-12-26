package io.github.ctorres345.hemisphere.core.jobs.rename

import io.github.ctorres345.hemisphere.core.fs.FileSystemProvider
import io.github.ctorres345.hemisphere.core.fs.testing.FakeVolumeRepository
import io.github.ctorres345.hemisphere.core.fs.testing.InMemoryProvider
import io.github.ctorres345.hemisphere.core.jobs.InternalEntries
import io.github.ctorres345.hemisphere.core.jobs.JobsTestKit
import io.github.ctorres345.hemisphere.core.jobs.RoomJobQueue
import io.github.ctorres345.hemisphere.core.jobs.VolumeLocks
import io.github.ctorres345.hemisphere.core.jobs.db.RecordEntity
import io.github.ctorres345.hemisphere.core.jobs.db.toEntity
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.EntryKey
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.JobId
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobRequest
import io.github.ctorres345.hemisphere.core.model.JobStatus
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.model.VolumeLimits
import io.github.ctorres345.hemisphere.core.model.andThen
import io.github.ctorres345.hemisphere.core.model.encode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout
import java.util.concurrent.ConcurrentHashMap

/**
 * Rename and new-folder runners over an [InMemoryProvider] seen through [CaseIgnoringProvider], behind
 * a real queue on an in-memory `state.db`. Long kinds get the [JobsTestKit.runner] gate, so a test
 * can hold a copy running. With [caseInsensitive] the volume folds names like exFAT; with [idAddressed]
 * entries have refs that follow them through renames, as on SAF. With [foldsUnannounced] the volume
 * folds names while its limits and paths say it does not, as Android's internal storage does. With
 * [keepsCaseApart] it holds `a` and `A` while its limits say it folds case, as a granted folder of a
 * cloud provider may.
 */
internal class RenameTestKit(
    caseInsensitive: Boolean = false,
    idAddressed: Boolean = false,
    foldsUnannounced: Boolean = false,
    keepsCaseApart: Boolean = false,
) {
    private val folds = (caseInsensitive || foldsUnannounced) && !keepsCaseApart
    val root: FsPath = FsPath.root(VOLUME, caseInsensitive, idAddressed)
    val memory = InMemoryProvider(caseInsensitive = folds, idAddressed = idAddressed)
    val provider = CaseIgnoringProvider(memory, folds)
    val volumes =
        FakeVolumeRepository(provider, root, if (caseInsensitive) VolumeLimits.EXFAT else VolumeLimits.NONE)
    val locks = VolumeLocks()
    val jobs = JobsTestKit()
    val renameRunner = RenameJobRunner(volumes, locks, jobs.database)

    /** Made on first use, so rows saved before it are loaded as an earlier run left them. */
    val queue: RoomJobQueue by lazy {
        jobs.queue(
            runners =
                JobKind.entries.associateWith { jobs.runner } +
                    mapOf(
                        JobKind.Rename to renameRunner,
                        JobKind.CreateFolder to CreateEntryJobRunner(volumes),
                        JobKind.CreateFile to CreateEntryJobRunner(volumes),
                    ),
            volumes = volumes,
        )
    }

    val recovery: RenameRecovery by lazy { RenameRecovery(jobs.database, queue, volumes, locks) }

    fun rename(
        entry: FsPath,
        newName: String,
    ) = JobRequest(JobKind.Rename, listOf(entry), newName = newName)

    /** Saves a rename row as a killed or failed earlier run left it, with [temp] as its saved temp path. */
    suspend fun savedRename(
        request: JobRequest,
        status: JobStatus,
        temp: FsPath?,
    ): JobId =
        JobId(
            jobs.database.jobs().insert(
                request.toEntity().copy(status = status.name, tempPath = temp?.encode()),
            ),
        )

    suspend fun awaitEnd(id: JobId): JobStatus =
        withTimeout(TIMEOUT_MS) {
            queue
                .observe()
                .first { list -> list.any { it.id == id && it.status.isFinished } }
                .first { it.id == id }
                .status
        }

    suspend fun records(id: JobId): List<RecordEntity> = jobs.database.jobs().records(id.value)

    /** Every name in [folder], sorted. */
    suspend fun names(folder: FsPath = root): List<String> {
        val names = mutableListOf<String>()
        memory.list(folder).collect { batch -> (batch as? FsResult.Ok)?.value?.forEach { names += it.name } }
        return names.sorted()
    }

    fun close() = jobs.close()

    companion object {
        val VOLUME = VolumeId("v")
        const val TIMEOUT_MS = 10_000L
        val DATA = byteArrayOf(1, 2, 3)
    }
}

/**
 * Some file systems accept a rename that only changes case and leave the name as it was. With
 * [ignoreCaseOnly] this provider does the same, so a test proves the temp-name step is needed.
 * It reports the name it was asked for, as a provider that works by path does.
 * [renames] counts every rename call.
 */
internal class CaseIgnoringProvider(
    private val inner: InMemoryProvider,
    private val folds: Boolean,
) : FileSystemProvider by inner {
    @Volatile var ignoreCaseOnly = true

    @Volatile var renames = 0

    /** A rename to one of these names fails with `Io`, once per name. */
    val failRenamesTo: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** The next rename to a temp name reaches the disk but answers with `Io`, as SAF may do. */
    @Volatile var failAfterTempRename = false

    /** The next rename to a name that is not a temp name lands under this name instead, as SAF may do. */
    @Volatile var keepNameOnce: String? = null

    /** The name in [keepNameOnce] is not reported: the caller hears that it got the name it asked for. */
    @Volatile var hidesKeptName = false

    @Volatile private var hold: RenameHold? = null

    /** Every name a stat asked for. */
    val asked: MutableSet<String> = ConcurrentHashMap.newKeySet()

    override suspend fun stat(path: FsPath): FsResult<Entry> {
        path.name?.let { asked += it }
        return inner.stat(path)
    }

    /** Holds the next rename after it reached the disk, until the test releases it. */
    fun holdNextRename(): RenameHold = RenameHold().also { hold = it }

    override suspend fun rename(
        path: FsPath,
        newName: String,
    ): FsResult<Entry> {
        renames++
        val kept = keepNameOnce?.takeIf { !newName.startsWith(".") }
        if (kept != null) keepNameOnce = null
        val held = hold.also { hold = null }
        val result =
            when {
                failRenamesTo.remove(newName) -> FsResult.Err(FsError.Io("injected"))
                kept != null -> inner.rename(path, kept).reportedAs(if (hidesKeptName) newName else kept)
                ignoreCaseOnly && isCaseOnly(path, newName) -> inner.stat(path).reportedAs(newName)
                else -> inner.rename(path, newName)
            }
        held?.let {
            it.entered.complete(Unit)
            it.released.await()
        }
        if (failAfterTempRename && newName.startsWith(InternalEntries.RENAME_TEMP_PREFIX)) {
            failAfterTempRename = false
            return result.andThen { FsResult.Err(FsError.Io("injected after the rename")) }
        }
        return result
    }

    private fun FsResult<Entry>.reportedAs(name: String): FsResult<Entry> =
        andThen { FsResult.Ok(it.copy(name = name)) }

    private fun isCaseOnly(
        path: FsPath,
        newName: String,
    ): Boolean {
        val old = path.name ?: return false
        return old != newName && folds &&
            EntryKey.of(path.volume, listOf(old), true) == EntryKey.of(path.volume, listOf(newName), true)
    }
}

/** A rename held after it reached the disk; see [CaseIgnoringProvider.holdNextRename]. */
internal class RenameHold {
    val entered = CompletableDeferred<Unit>()
    val released = CompletableDeferred<Unit>()

    suspend fun awaitEntered() = withTimeout(RenameTestKit.TIMEOUT_MS) { entered.await() }

    fun release() = released.complete(Unit)
}
