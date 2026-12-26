package io.github.ctorres345.hemisphere.core.domain.files

import io.github.ctorres345.hemisphere.core.data.settings.SettingsRepository
import io.github.ctorres345.hemisphere.core.fs.DefaultDispatcher
import io.github.ctorres345.hemisphere.core.fs.VolumeRepository
import io.github.ctorres345.hemisphere.core.jobs.InternalEntries
import io.github.ctorres345.hemisphere.core.jobs.JobQueue
import io.github.ctorres345.hemisphere.core.model.EntryKey
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.JobState
import io.github.ctorres345.hemisphere.core.model.isHiddenName
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.produceIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.selects.select
import javax.inject.Inject

/** How many items [folder] holds, without the app's own and what the user does not show; null when not readable. */
data class FolderCount(
    val folder: FsPath,
    val items: Int?,
)

/**
 * Counts the items of the folders on screen, one folder at a time, so a list of folders can say how much each
 * holds without reading what is not looked at. A folder scrolled away before its turn is not counted.
 *
 * Each folder is counted once. It is counted again when a job that touched it finishes, and on each `resumed`
 * signal, as another app may have changed it, and when hidden files are shown or not from now on. The flow never
 * ends.
 */
class ObserveFolderCountsUseCase
    @Inject
    constructor(
        private val volumes: VolumeRepository,
        private val jobs: JobQueue,
        private val settings: SettingsRepository,
        @param:DefaultDispatcher private val defaultDispatcher: CoroutineDispatcher,
    ) {
        /** [shown] is the folders on screen now, in the order to count them; it starts again with each collector. */
        @OptIn(ExperimentalCoroutinesApi::class) // transformLatest
        operator fun invoke(
            shown: Flow<List<FsPath>>,
            resumed: Flow<Unit> = emptyFlow(),
        ): Flow<FolderCount> =
            settings
                .observeShowHidden()
                .transformLatest { showsHidden -> emitCounts(shown, resumed, showsHidden) }
                .flowOn(defaultDispatcher)

        /**
         * One folder is read at a time. That reading goes on while events come and go, and stops only when its folder
         * leaves the screen or may have changed, so scrolling past a huge folder does not read it from the start again.
         */
        private suspend fun FlowCollector<FolderCount>.emitCounts(
            shown: Flow<List<FsPath>>,
            resumed: Flow<Unit>,
            showsHidden: Boolean,
        ) = coroutineScope {
            val events =
                merge(
                    shown.map { Event.Shown(it) },
                    resumed.map { Event.Resumed },
                    jobs.observeJustFinished().map { Event.JobsFinished(it) },
                ).produceIn(this)
            val folders = Folders()
            var reading: Reading? = null
            while (true) {
                reading =
                    reading ?: folders.next()?.let { Reading(it, async { FolderCount(it, count(it, showsHidden)) }) }
                select {
                    events.onReceive { event ->
                        val current = reading
                        if (!folders.keepsReading(current?.dir, event)) {
                            current?.count?.cancel()
                            reading = null
                        }
                    }
                    reading?.count?.onAwait { count ->
                        folders.counted(count.folder)
                        reading = null
                        emit(count)
                    }
                }
            }
        }

        private suspend fun count(
            dir: FsPath,
            showsHidden: Boolean,
        ): Int? {
            val provider = (volumes.providerFor(dir.volume) as? FsResult.Ok)?.value
            val names = (provider?.childNames(dir) as? FsResult.Ok)?.value
            return names?.count { !InternalEntries.isInternal(it) && (showsHidden || !isHiddenName(it)) }
        }
    }

private class Reading(
    val dir: FsPath,
    val count: Deferred<FolderCount>,
)

private class Folders {
    private var onScreen = emptyList<FsPath>()
    private val counted = HashMap<EntryKey, FsPath>()

    fun next(): FsPath? = onScreen.firstOrNull { it.key !in counted }

    fun counted(dir: FsPath) {
        counted[dir.key] = dir
    }

    /** Takes in [event]. False when the folder being [read] is gone from the screen or may have changed. */
    fun keepsReading(
        read: FsPath?,
        event: Event,
    ): Boolean =
        when (event) {
            is Event.Shown -> {
                onScreen = event.folders
                onScreen.any { it.key == read?.key }
            }

            is Event.JobsFinished -> {
                counted.values.removeAll { dir -> event.jobs.any { it.changesCountOf(dir) } }
                read == null || event.jobs.none { it.changesCountOf(read) }
            }

            Event.Resumed -> {
                counted.clear()
                false
            }
        }
}

private sealed interface Event {
    data class Shown(
        val folders: List<FsPath>,
    ) : Event

    data class JobsFinished(
        val jobs: List<JobState>,
    ) : Event

    data object Resumed : Event
}
