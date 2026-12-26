package io.github.ctorres345.hemisphere.core.domain.files

import io.github.ctorres345.hemisphere.core.fs.AppHomeVolume
import io.github.ctorres345.hemisphere.core.fs.VolumeRepository
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.core.model.VolumeId
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.runningFold
import kotlinx.coroutines.launch
import javax.inject.Inject

/** One volume in Places. [freeBytes] is null until it is read, or when the volume does not say. */
data class Place(
    val volume: Volume,
    val freeBytes: Long? = null,
)

/** What Places lists. Until [settled], a card or drive that is still being checked at start may be missing. */
data class PlaceList(
    val places: List<Place>,
    val settled: Boolean = true,
)

/**
 * Streams the volumes Places lists, each with its free space, and emits again when one mounts or goes
 * away. The list comes first, then each free space as it is read, so a slow card holds nothing else back,
 * not even when the app starts: [PlaceList.settled] says whether a missing card is really out.
 * The free space is read again on each [refresh][invoke]; until then the last value stays.
 *
 * The app's own folder is left out: Android deletes it with the app, so it is no place to keep files.
 */
class ObservePlacesUseCase
    @Inject
    constructor(
        private val observeVolumes: ObserveVolumesUseCase,
        private val volumes: VolumeRepository,
    ) {
        operator fun invoke(refresh: Flow<Unit> = emptyFlow()): Flow<PlaceList> {
            val listed = listed()
            val free = freeSpaces(listed.map { it.volumes }, refresh)
            return combine(listed, free, ::placesOf).distinctUntilChanged()
        }

        private class Listed(
            val volumes: List<Volume>,
            val settled: Boolean,
        )

        /** Never a list from before the volumes were settled after one that is. */
        private fun listed(): Flow<Listed> =
            channelFlow {
                suspend fun sendAll(settled: Boolean) =
                    observeVolumes().collect { list -> send(Listed(list.filter { it.id != AppHomeVolume }, settled)) }
                val early = launch { sendAll(settled = false) }
                volumes.awaitRemovableVolumes()
                early.cancelAndJoin()
                sendAll(settled = true)
            }

        private fun placesOf(
            listed: Listed,
            free: Map<VolumeId, Long?>,
        ) = PlaceList(listed.volumes.map { Place(it, free[it.id]) }, listed.settled)

        /**
         * One read at a time per volume, each on its own: a card that hangs in the system call, which
         * cancelling does not interrupt, holds back neither the list nor the other volumes' free space.
         */
        private fun freeSpaces(
            listed: Flow<List<Volume>>,
            refresh: Flow<Unit>,
        ): Flow<Map<VolumeId, Long?>> {
            val reads =
                channelFlow<Pair<VolumeId, Long?>> {
                    val running = mutableMapOf<VolumeId, Job>()
                    combine(listed, refresh.onStart { emit(Unit) }) { list, _ -> list }.collect { list ->
                        val idle = list.map { it.id }.filter { running[it]?.isActive != true }
                        idle.forEach { id -> running[id] = launch { send(id to freeSpace(id)) } }
                    }
                }
            return reads.runningFold(emptyMap()) { free, read -> free + read }
        }

        private suspend fun freeSpace(volume: VolumeId): Long? {
            val provider = (volumes.providerFor(volume) as? FsResult.Ok)?.value ?: return null
            return (provider.freeSpace(volume) as? FsResult.Ok)?.value
        }
    }
