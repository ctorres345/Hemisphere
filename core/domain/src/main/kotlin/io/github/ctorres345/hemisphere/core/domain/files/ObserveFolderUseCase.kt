package io.github.ctorres345.hemisphere.core.domain.files

import io.github.ctorres345.hemisphere.core.data.settings.SettingsRepository
import io.github.ctorres345.hemisphere.core.data.user.FolderViewRepository
import io.github.ctorres345.hemisphere.core.fs.DefaultDispatcher
import io.github.ctorres345.hemisphere.core.fs.FileSystemProvider
import io.github.ctorres345.hemisphere.core.fs.VolumeRepository
import io.github.ctorres345.hemisphere.core.jobs.JobQueue
import io.github.ctorres345.hemisphere.core.model.EntryKey
import io.github.ctorres345.hemisphere.core.model.FolderSort
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.JobId
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobState
import io.github.ctorres345.hemisphere.core.model.JobStatus
import io.github.ctorres345.hemisphere.core.model.Listing
import io.github.ctorres345.hemisphere.core.model.ViewMode
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.model.archive
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.produceIn
import kotlinx.coroutines.flow.transform
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/**
 * Streams a folder as [Listing]s (architecture §3): every entry read so far, in the folder's saved
 * sort (folders first), with that sort and `complete = false` until the last batch. The app's own
 * entries (Trash, temp files) are never listed, and hidden files only when the user shows them. An error
 * part-way keeps what was read and ends that reading.
 *
 * When the folder's sort or view changes, or hidden files are shown or not from now on, the last listing is
 * sent again that way.
 *
 * The folder is read again when the provider signals a change (only a provider with `watch`), or on each
 * [resumed] signal when the provider cannot watch: [REFRESH_DEBOUNCE] after the last of a run of changes, and
 * at least every [REFRESH_MAX_WAIT] while the run goes on. When a job that touched the folder finishes, it is
 * read again at once, after a reading that is already running; a cancelled job counts as a change, as
 * its clean-up comes after its status. A re-read is sent once, complete, so rows the screen keys by
 * `EntryKey` stay put. The flow never ends; cancelling its collector stops the watch.
 *
 * When the folder's volume goes away the listing is empty with that error, and once it is back the folder is
 * read from the start.
 */
class ObserveFolderUseCase
    @Inject
    constructor(
        private val volumes: VolumeRepository,
        private val folderViews: FolderViewRepository,
        private val jobs: JobQueue,
        private val settings: SettingsRepository,
        @param:DefaultDispatcher private val defaultDispatcher: CoroutineDispatcher,
    ) {
        /**
         * [resumed] signals that the screen came back; it relists only a folder whose provider cannot watch.
         * [withHidden] lists hidden files whatever the user's setting is.
         */
        operator fun invoke(
            dir: FsPath,
            resumed: Flow<Unit> = emptyFlow(),
            withHidden: Boolean = false,
        ): Flow<Listing> =
            flow {
                val showsHidden = if (withHidden) flowOf(true) else settings.observeShowHidden()
                val shown = combine(sorted(dir, resumed, SortAsRead()), showsHidden, Listing::showing)
                emitAll(
                    combine(shown, folderViews.viewOf(dir, settings)) { listing, view -> listing.copy(view = view) },
                )
            }.flowOn(defaultDispatcher)

        /** Each listing as read, in the latest saved sort; a new sort re-sorts the last listing. */
        private fun sorted(
            dir: FsPath,
            resumed: Flow<Unit>,
            sorter: SortAsRead,
        ): Flow<Listing> = combine(readAndRefresh(dir, resumed), savedSort(dir), sorter::sorted)

        /** The folder's saved sort. One that cannot be read uses the default. */
        private fun savedSort(dir: FsPath): Flow<FolderSort> =
            folderViews.observe(dir).catch { emit(FolderSort.DEFAULT) }

        /** The folder on whatever serves its volume now, or why nothing does. */
        @OptIn(ExperimentalCoroutinesApi::class) // transformLatest
        private fun readAndRefresh(
            dir: FsPath,
            resumed: Flow<Unit>,
        ): Flow<Listing> =
            flow {
                volumes.awaitVolume(dir.volume)
                var before: FsResult<FileSystemProvider>? = null
                emitAll(
                    providers(dir.volume).transformLatest { found ->
                        val last = before
                        before = found
                        when (found) {
                            is FsResult.Err -> {
                                emit(Listing(emptyList(), complete = true, error = found.error))
                            }

                            is FsResult.Ok -> {
                                emitAll(refreshing(found.value, dir, resumed, firstRead(last, found.value, dir)))
                            }
                        }
                    },
                )
            }

        /** How [dir] is read when [provider] starts to serve it, after [last]: null when it is the first. */
        private fun firstRead(
            last: FsResult<FileSystemProvider>?,
            provider: FileSystemProvider,
            dir: FsPath,
        ): Flow<Listing> =
            when (last) {
                null -> readFolder(provider, dir)

                is FsResult.Err -> readJustBack(provider, dir)

                // Only served in another way, as after a grant: the rows stay until all is read.
                is FsResult.Ok -> flow { emit(readFolder(provider, dir).last()) }
            }

        /** What serves [volume]: at once, then each time that changes, as when its card is pulled or put back. */
        private fun providers(volume: VolumeId): Flow<FsResult<FileSystemProvider>> =
            volumes
                .observeVolumes()
                .map {}
                .onStart { emit(Unit) }
                .map { volumes.providerFor(volume) }
                .distinctUntilChanged()

        /**
         * [firstRead] as it streams, then one complete listing per refresh. A refresh waits for the
         * one before it; refreshes asked for meanwhile become one, as a later reading sees every change.
         */
        private fun refreshing(
            provider: FileSystemProvider,
            dir: FsPath,
            resumed: Flow<Unit>,
            firstRead: Flow<Listing>,
        ): Flow<Listing> {
            val changes = if (provider.capabilities.watch) provider.observe(dir) else resumed
            return refreshes(changes, finishedJobsIn(dir))
                .map { false }
                .onStart { emit(true) }
                .buffer(capacity = 1, onBufferOverflow = BufferOverflow.DROP_LATEST)
                .transform { first -> if (first) emitAll(firstRead) else emit(readFolder(provider, dir).last()) }
        }

        /**
         * When to read the folder again. One coroutine takes the signals in turn, so a refresh ends the run
         * of [changes] before it, and the next change starts a new one. A signal that a timeout drops needs
         * no care: the refresh right after it reads later than what it signalled.
         */
        private fun refreshes(
            changes: Flow<Unit>,
            finishedJobs: Flow<Signal>,
        ): Flow<Unit> =
            flow<Unit> {
                coroutineScope {
                    val signals =
                        merge(changes.map { Signal.Changed }, finishedJobs).produceIn(this)
                    for (first in signals) {
                        if (first == Signal.Changed) {
                            withTimeoutOrNull(REFRESH_MAX_WAIT) { signals.awaitQuietOrJob() }
                        }
                        emit(Unit)
                    }
                }
            }

        /** Returns once no change came for [REFRESH_DEBOUNCE], or as soon as a job finished. */
        private suspend fun ReceiveChannel<Signal>.awaitQuietOrJob() {
            do {
                val next = withTimeoutOrNull(REFRESH_DEBOUNCE) { receiveCatching().getOrNull() }
            } while (next == Signal.Changed)
        }

        /**
         * A signal each time a job that touched [dir] finishes. Jobs finished before collecting are not
         * counted, and each finished job is checked against [dir] once.
         */
        private fun finishedJobsIn(dir: FsPath): Flow<Signal> =
            jobs.observeJustFinished().transform { finished ->
                val ended = finished.filter { it.touches(dir) }
                if (ended.any { it.status != JobStatus.Cancelled }) emit(Signal.JobFinished)
                if (ended.any { it.status == JobStatus.Cancelled }) emit(Signal.Changed)
            }

        private enum class Signal { Changed, JobFinished }

        companion object {
            /** How long the folder must stay quiet before a change relists it, so a short burst relists once. */
            val REFRESH_DEBOUNCE: Duration = 300.milliseconds

            /** The longest a change waits in a folder that never goes quiet, such as during a long copy. */
            val REFRESH_MAX_WAIT: Duration = 2.seconds
        }
    }

/** The view the user chose for the folder [dir], or their default. */
private fun FolderViewRepository.viewOf(
    dir: FsPath,
    settings: SettingsRepository,
): Flow<ViewMode> {
    val default = settings.settings.map { it.viewMode }.distinctUntilChanged()
    return combine(observeView(dir).catch { emit(null) }, default) { own, other -> own ?: other }
}

/** The jobs that finish from now on, each once. Those finished before collecting are not counted. */
internal fun JobQueue.observeJustFinished(): Flow<List<JobState>> =
    flow {
        var known: Set<JobId>? = null
        observe().collect { states ->
            val finished = states.filter { it.status.isFinished }
            val before = known
            known = finished.mapTo(HashSet()) { it.id }
            val ended = if (before == null) emptyList() else finished.filter { it.id !in before }
            if (ended.isNotEmpty()) emit(ended)
        }
    }

/**
 * Whether this job changed [dir]'s entries: [dir] is its destination, holds one of its roots (a rename,
 * a new folder, an entry moved or deleted), or is a root or inside one (a folder moved away).
 * A restore's roots are in Trash and do not say where its items went, so it counts for every folder on
 * their volume. A folder inside an archive is touched with the archive.
 */
internal fun JobState.touches(dir: FsPath): Boolean =
    dir.archive?.let { changed(it) || changed(it.parent()) } ?: changed(dir)

private fun JobState.changed(dir: FsPath): Boolean {
    if (kind == JobKind.Restore) return roots.any { it.volume == dir.volume }
    val open = dir.nameKey()
    val target = destination
    return (target != null && open == target.nameKey()) ||
        roots.any { root -> open == root.parent().nameKey() || dir.isInside(root) }
}

/** True when this path is [other] or lies below it, by name. */
private fun FsPath.isInside(other: FsPath): Boolean =
    volume == other.volume &&
        segments.size >= other.segments.size &&
        EntryKey.of(volume, segments.subList(0, other.segments.size), caseInsensitive) == other.nameKey()

/**
 * The name-based key, also on an id-addressed volume: a job's paths and the open folder may differ in
 * whether they carry a ref, and `parent()` drops it, so comparing by `==` would miss the match.
 */
internal fun FsPath.nameKey(): EntryKey = EntryKey.of(volume, segments, caseInsensitive)
