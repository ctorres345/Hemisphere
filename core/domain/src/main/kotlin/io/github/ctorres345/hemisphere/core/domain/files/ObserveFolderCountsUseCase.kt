package io.github.ctorres345.hemisphere.core.domain.files

import io.github.ctorres345.hemisphere.core.fs.DefaultDispatcher
import io.github.ctorres345.hemisphere.core.fs.VolumeRepository
import io.github.ctorres345.hemisphere.core.jobs.InternalEntries
import io.github.ctorres345.hemisphere.core.jobs.JobQueue
import io.github.ctorres345.hemisphere.core.model.EntryKey
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.JobState
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.transformLatest
import javax.inject.Inject

/** How many items [folder] holds, without the app's own; null when that cannot be read. */
data class FolderCount(
    val folder: FsPath,
    val items: Int?,
)

/**
 * Counts the items of the folders on screen, one folder at a time, so a list of folders can say how much each
 * holds without reading what is not looked at. A folder scrolled away before its turn is not counted.
 *
 * Each folder is counted once. It is counted again when a job that touched it finishes, and on each `resumed`
 * signal, as another app may have changed it. The flow never ends.
 */
class ObserveFolderCountsUseCase
    @Inject
    constructor(
        private val volumes: VolumeRepository,
        private val jobs: JobQueue,
        @param:DefaultDispatcher private val defaultDispatcher: CoroutineDispatcher,
    ) {
        /** [shown] is the folders on screen now, in the order to count them. */
        operator fun invoke(
            shown: Flow<List<FsPath>>,
            resumed: Flow<Unit> = emptyFlow(),
        ): Flow<FolderCount> = flow { emitAll(counts(shown, resumed)) }.flowOn(defaultDispatcher)

        @OptIn(ExperimentalCoroutinesApi::class) // transformLatest
        private fun counts(
            shown: Flow<List<FsPath>>,
            resumed: Flow<Unit>,
        ): Flow<FolderCount> {
            var onScreen = emptyList<FsPath>()
            val counted = HashMap<EntryKey, FsPath>()
            val events =
                merge(
                    shown.map { Event.Shown(it) },
                    resumed.map { Event.Resumed },
                    jobs.observeJustFinished().map { Event.JobsFinished(it) },
                )
            return events.transformLatest { event ->
                // Runs before the first suspension, so a newer event never skips it.
                when (event) {
                    is Event.Shown -> onScreen = event.folders
                    is Event.JobsFinished -> counted.values.removeAll { dir -> event.jobs.any { it.touches(dir) } }
                    Event.Resumed -> counted.clear()
                }
                for (dir in onScreen) {
                    if (dir.key in counted) continue
                    emit(FolderCount(dir, count(dir)))
                    counted[dir.key] = dir
                }
            }
        }

        private suspend fun count(dir: FsPath): Int? =
            when (val provider = volumes.providerFor(dir.volume)) {
                is FsResult.Err -> {
                    null
                }

                is FsResult.Ok -> {
                    when (val names = provider.value.childNames(dir)) {
                        is FsResult.Err -> null
                        is FsResult.Ok -> names.value.count { !InternalEntries.isInternal(it) }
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
    }
