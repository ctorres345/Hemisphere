package io.github.ctorres345.hemisphere.core.domain.files

import io.github.ctorres345.hemisphere.core.fs.AppHomeVolume
import io.github.ctorres345.hemisphere.core.fs.VolumeRepository
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.core.model.VolumeId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.transformLatest
import javax.inject.Inject

/** One volume in Places. [freeBytes] is null until it is read, or when the volume does not say. */
data class Place(
    val volume: Volume,
    val freeBytes: Long? = null,
)

/**
 * Streams the volumes Places lists, each with its free space, and emits again when one mounts or goes
 * away. The list comes first, then each free space as it is read, so a slow card holds nothing else back.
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
        operator fun invoke(refresh: Flow<Unit> = emptyFlow()): Flow<List<Place>> {
            val listed = observeVolumes().map { list -> list.filter { it.id != AppHomeVolume } }
            return combine(listed, freeSpaces(listed, refresh), ::placesOf).distinctUntilChanged()
        }

        private fun placesOf(
            list: List<Volume>,
            free: Map<VolumeId, Long?>,
        ): List<Place> = list.map { Place(it, free[it.id]) }

        /**
         * A flow of its own, so the list never waits for it: cancelling a read does not interrupt a card
         * that hangs in the system call.
         */
        @OptIn(ExperimentalCoroutinesApi::class)
        private fun freeSpaces(
            listed: Flow<List<Volume>>,
            refresh: Flow<Unit>,
        ): Flow<Map<VolumeId, Long?>> =
            flow<Map<VolumeId, Long?>> {
                var free = emptyMap<VolumeId, Long?>()
                emit(free)
                val reads =
                    combine(listed, refresh.onStart { emit(Unit) }) { list, _ -> list }
                        .transformLatest<List<Volume>, Pair<VolumeId, Long?>> { list ->
                            emitAll(list.map { flow { emit(it.id to freeSpace(it.id)) } }.merge())
                        }
                reads.collect { read ->
                    free = free + read
                    emit(free)
                }
            }

        private suspend fun freeSpace(volume: VolumeId): Long? {
            val provider = (volumes.providerFor(volume) as? FsResult.Ok)?.value ?: return null
            return (provider.freeSpace(volume) as? FsResult.Ok)?.value
        }
    }
