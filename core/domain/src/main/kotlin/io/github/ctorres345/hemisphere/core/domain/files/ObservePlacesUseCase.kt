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
        @OptIn(ExperimentalCoroutinesApi::class)
        operator fun invoke(refresh: Flow<Unit> = emptyFlow()): Flow<List<Place>> =
            flow<List<Place>> {
                var free = emptyMap<VolumeId, Long?>()
                val listed =
                    combine(observeVolumes(), refresh.onStart { emit(Unit) }) { list, _ ->
                        list.filter { it.id != AppHomeVolume }
                    }
                emitAll(
                    listed.transformLatest<List<Volume>, List<Place>> { list ->
                        emit(list.map { Place(it, free[it.id]) })
                        val reads = list.map { volume -> flow { emit(volume.id to freeSpace(volume.id)) } }
                        reads.merge().collect { read ->
                            free = free + read
                            emit(list.map { Place(it, free[it.id]) })
                        }
                    },
                )
            }.distinctUntilChanged()

        private suspend fun freeSpace(volume: VolumeId): Long? {
            val provider = (volumes.providerFor(volume) as? FsResult.Ok)?.value ?: return null
            return (provider.freeSpace(volume) as? FsResult.Ok)?.value
        }
    }
