package io.github.ctorres345.hemisphere.core.domain.files

import io.github.ctorres345.hemisphere.core.data.settings.SettingsRepository
import io.github.ctorres345.hemisphere.core.fs.AppHomeVolume
import io.github.ctorres345.hemisphere.core.fs.DefaultDispatcher
import io.github.ctorres345.hemisphere.core.fs.VolumeRepository
import io.github.ctorres345.hemisphere.core.jobs.JobQueue
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.LocatedEntry
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.model.root
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.produceIn
import kotlinx.coroutines.flow.transformLatest
import javax.inject.Inject

/**
 * What a search has found so far. [complete] once every folder was looked into, or [limited] when it stopped at
 * [SearchFilesUseCase.MAX_RESULTS]. [gone] are the volumes that were taken out meanwhile, with their results.
 */
data class SearchResults(
    val found: List<LocatedEntry>,
    val complete: Boolean,
    val limited: Boolean = false,
    val gone: Set<VolumeId> = emptySet(),
)

/**
 * Finds files and folders by name, in a folder and all below it or on every storage (architecture §3 "Search").
 *
 * The folders near the start come first, and what was found so far is sent while the search goes on. A folder that
 * cannot be read is skipped. The app's own files, what Android keeps private and what a link leads to are never looked
 * into, and hidden files and folders only when the user shows them; when that changes the search starts again.
 *
 * The flow never ends. A folder that a finished job changed is read again, so the results follow a rename, a move or a
 * delete, and a volume that comes or goes while every storage is searched takes its results along. Cancelling the
 * collector stops the search.
 */
class SearchFilesUseCase
    @Inject
    constructor(
        private val volumes: VolumeRepository,
        private val getFolderLock: GetFolderLockUseCase,
        private val jobs: JobQueue,
        private val settings: SettingsRepository,
        @param:DefaultDispatcher private val defaultDispatcher: CoroutineDispatcher,
    ) {
        /** Looks for [query] in [within], or on every storage when it is null. */
        @OptIn(ExperimentalCoroutinesApi::class) // transformLatest
        operator fun invoke(
            query: NameQuery,
            within: FsPath?,
        ): Flow<SearchResults> =
            settings
                .observeShowHidden()
                .transformLatest { showsHidden ->
                    search(FolderSearch(volumes, getFolderLock, query, showsHidden), within)
                }.conflate()
                .flowOn(defaultDispatcher)

        private suspend fun FlowCollector<SearchResults>.search(
            search: FolderSearch,
            within: FsPath?,
        ) = coroutineScope {
            val events =
                merge(
                    starts(within),
                    jobs.observeJustFinished().map(SearchEvent::JobsFinished),
                ).produceIn(this)
            for (first in events) {
                search.take(first)
                while (search.hasMore) {
                    search.readNext { emit(search.results(complete = false)) }
                    generateSequence { events.tryReceive().getOrNull() }.forEach(search::take)
                }
                emit(search.results(complete = true))
            }
        }

        private fun starts(within: FsPath?): Flow<SearchEvent> =
            if (within == null) {
                volumes.observeVolumes().map { list ->
                    val open = list.filter { it.access.browsable && it.id != AppHomeVolume }
                    SearchEvent.StartsChanged(open.map { it.root() })
                }
            } else {
                flow {
                    volumes.awaitVolume(within.volume)
                    emit(SearchEvent.StartsChanged(listOf(within)))
                }
            }

        companion object {
            /** A search stops at this many results: more than anyone reads, and few enough to keep on screen. */
            const val MAX_RESULTS = 1_000
        }
    }
